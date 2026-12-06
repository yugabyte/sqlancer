package sqlancer.yugabyte.ysql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import sqlancer.IgnoreMeException;
import sqlancer.MainOptions;
import sqlancer.Randomly;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.yugabyte.YugabyteBugs;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLColumn;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLDataType;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLTable;
import sqlancer.yugabyte.ysql.ast.YSQLCastOperation;
import sqlancer.yugabyte.ysql.ast.YSQLConstant;
import sqlancer.yugabyte.ysql.ast.YSQLExpression;
import sqlancer.yugabyte.ysql.ast.YSQLInOperation;
import sqlancer.yugabyte.ysql.ast.YSQLRowComparison;
import sqlancer.yugabyte.ysql.ast.YSQLRowComparison.RowComparisonOperator;
import sqlancer.yugabyte.ysql.gen.YSQLAddColumnDefaultGenerator;
import sqlancer.yugabyte.ysql.gen.YSQLExpressionGenerator;
import sqlancer.yugabyte.ysql.gen.YSQLMaterializedViewIndexGenerator;
import sqlancer.yugabyte.ysql.gen.YSQLMergeScanQueryGenerator;
import sqlancer.yugabyte.ysql.gen.YSQLSetGenerator;
import sqlancer.yugabyte.ysql.gen.YSQLTableGenerator;
import sqlancer.yugabyte.ysql.oracle.YSQLScanGUCOracle;

public class TestYSQLRecentCoverage {

    @Test
    public void rowComparisonsPreserveNullsAndOperators() {
        for (RowComparisonOperator op : RowComparisonOperator.values()) {
            YSQLRowComparison row = new YSQLRowComparison(
                    List.of(YSQLConstant.createIntConstant(0), YSQLConstant.createTextConstant("a")),
                    List.of(YSQLConstant.createIntConstant(0), YSQLConstant.createNullConstant()), op);
            assertEquals("((0, 'a') " + op.getTextRepresentation() + " (0, NULL))", YSQLVisitor.asString(row));
            assertEquals(YSQLDataType.BOOLEAN, row.getExpressionType());
            assertNull(row.getExpectedValue());
            assertTrue(YSQLVisitor.asExpectedValues(row).contains("NULL"));
        }
    }

    @Test
    public void rowComparisonsRejectInvalidArityAndCopyInputs() {
        List<YSQLExpression> one = List.of(YSQLConstant.createIntConstant(1));
        assertThrows(IllegalArgumentException.class, () -> new YSQLRowComparison(one, one, RowComparisonOperator.LESS));
        List<YSQLExpression> two = new ArrayList<>(List.of(one.get(0), one.get(0)));
        assertThrows(IllegalArgumentException.class, () -> new YSQLRowComparison(one, two, RowComparisonOperator.LESS));
        YSQLRowComparison row = new YSQLRowComparison(two, two, RowComparisonOperator.LESS);
        two.clear();
        assertEquals("((1, 1) < (1, 1))", YSQLVisitor.asString(row));
    }

    @Test
    public void materializedViewIndexLeavesNonEquatablePayloadOutOfKey() {
        YSQLTable view = new YSQLTable("mv0",
                List.of(new YSQLColumn("id", YSQLDataType.INT), new YSQLColumn("payload", YSQLDataType.JSON)),
                List.of(), YSQLTable.TableType.MATERIALIZED_VIEW, List.of(), false, false);
        YSQLGlobalState state = stateWithTables(List.of(view));
        String sql = YSQLMaterializedViewIndexGenerator.create(state).getQueryString();
        assertTrue(sql.startsWith("CREATE UNIQUE INDEX i"));
        assertTrue(sql.contains(" ON mv0(id)"));
        assertFalse(sql.contains("payload"));
        assertTrue(YSQLMaterializedViewIndexGenerator.create(state).couldAffectSchema());
        assertThrows(IgnoreMeException.class,
                () -> YSQLMaterializedViewIndexGenerator.create(stateWithTables(List.of())));
    }

    @Test
    public void seededGeneratorReachesNewPredicateShapes() {
        YSQLGlobalState state = stateWithTables(List.of());
        state.setMainOptions(new MainOptions());
        state.setDbmsSpecificOptions(new YSQLOptions());
        YSQLExpressionGenerator generator = new YSQLExpressionGenerator(state)
                .setColumns(List.of(new YSQLColumn("a", YSQLDataType.INT), new YSQLColumn("b", YSQLDataType.TEXT)));
        boolean rowWithNull = false;
        boolean crossTypeIn = false;
        boolean hashRange = false;
        for (int i = 0; i < 5000 && !(rowWithNull && crossTypeIn && hashRange); i++) {
            try {
                YSQLExpression expression = generator.generateExpression(YSQLDataType.BOOLEAN);
                if (expression instanceof YSQLRowComparison) {
                    rowWithNull |= ((YSQLRowComparison) expression).getRight().stream()
                            .anyMatch(e -> e instanceof YSQLConstant && ((YSQLConstant) e).isNull());
                }
                if (expression instanceof YSQLInOperation) {
                    YSQLInOperation in = (YSQLInOperation) expression;
                    crossTypeIn |= in.getListElements().stream().anyMatch(e -> e instanceof YSQLCastOperation
                            && e.getExpressionType() != in.getExpr().getExpressionType());
                }
                hashRange |= YSQLVisitor.asString(expression).contains("yb_hash_code(");
            } catch (IgnoreMeException ignored) {
                // Skip unsupported expressions.
            }
        }
        assertTrue(rowWithNull, "row comparison with a NULL subkey was not generated");
        assertTrue(crossTypeIn, "cross-type IN list was not generated");
        assertTrue(hashRange, "hash-code range was not generated");
    }

    @Test
    public void stressFailuresAreExpectedErrors() {
        boolean saved = YugabyteBugs.bugDistinctJoinPathkeyNotFound;
        try {
            YugabyteBugs.bugDistinctJoinPathkeyNotFound = true;
            ExpectedErrors fetch = new ExpectedErrors();
            YSQLErrors.addCommonFetchErrors(fetch);
            assertTrue(fetch.errorIsExpected("ERROR: could not find pathkey item to sort"));
            YugabyteBugs.bugDistinctJoinPathkeyNotFound = false;
            ExpectedErrors fixed = new ExpectedErrors();
            YSQLErrors.addCommonFetchErrors(fixed);
            assertFalse(fixed.errorIsExpected("ERROR: could not find pathkey item to sort"));
        } finally {
            YugabyteBugs.bugDistinctJoinPathkeyNotFound = saved;
        }
        ExpectedErrors expression = new ExpectedErrors();
        YSQLErrors.addCommonExpressionErrors(expression);
        assertTrue(expression.errorIsExpected("ERROR: DECIMAL does not support NaN yet"));
        YSQLTable table = new YSQLTable("t0", List.of(new YSQLColumn("c0", YSQLDataType.INT)), List.of(),
                YSQLTable.TableType.STANDARD, List.of(), false, false);
        assertTrue(YSQLAddColumnDefaultGenerator.create(stateWithTables(List.of(table))).getExpectedErrors()
                .errorIsExpected("ERROR: integer out of range"));
        assertTrue(YSQLProvider.isRetryableDatabaseCreationError(new SQLException(
                "ERROR: Namespace deletion not allowed when State = DELETING: IN_TRANSITION_CAN_RETRY")));
    }

    @Test
    public void emptyArrayComparisonsFollowOuterJoinBugFlag() {
        boolean saved = YugabyteBugs.bugEmptyArrayComparisonReducesOuterJoin;
        try {
            YugabyteBugs.bugEmptyArrayComparisonReducesOuterJoin = true;
            assertEquals(0, countArrayComparisons(true));
            YugabyteBugs.bugEmptyArrayComparisonReducesOuterJoin = false;
            assertTrue(countArrayComparisons(true) > 0, "empty array comparison was not generated");
        } finally {
            YugabyteBugs.bugEmptyArrayComparisonReducesOuterJoin = saved;
        }
        assertTrue(countArrayComparisons(false) > 0, "array comparison was not generated");
    }

    private static int countArrayComparisons(boolean emptyOnly) {
        YSQLGlobalState state = stateWithTables(List.of());
        state.setMainOptions(new MainOptions());
        state.setDbmsSpecificOptions(new YSQLOptions());
        YSQLExpressionGenerator generator = new YSQLExpressionGenerator(state)
                .setColumns(List.of(new YSQLColumn("a", YSQLDataType.INT), new YSQLColumn("b", YSQLDataType.TEXT)));
        int count = 0;
        for (int i = 0; i < 5000; i++) {
            try {
                String sql = YSQLVisitor.asString(generator.generateExpression(YSQLDataType.BOOLEAN));
                if (sql.contains(emptyOnly ? "ARRAY[]" : "ARRAY[")) {
                    count++;
                }
            } catch (IgnoreMeException ignored) {
                // Skip unsupported expressions.
            }
        }
        return count;
    }

    @Test
    public void mergeScanPutsIncludeColumnInHashCodeEquivalenceClass() {
        List<YSQLColumn> columns = List.of(new YSQLColumn("c0", YSQLDataType.INT),
                new YSQLColumn("c1", YSQLDataType.INT), new YSQLColumn("c2", YSQLDataType.INT),
                new YSQLColumn("c3", YSQLDataType.INT),
                new YSQLColumn("c4", YSQLDataType.INT, "(yb_hash_code(c0) % 4)"));
        YSQLTable table = new YSQLTable("t0", columns, List.of(), YSQLTable.TableType.STANDARD, List.of(), false,
                false);
        assertEquals(
                "SELECT /*+IndexOnlyScan(t0 t0_hc_idx)*/ c0, c1, c3 FROM t0 WHERE c0 IN (1, 2)"
                        + " AND yb_hash_code(c0) = c3 ORDER BY yb_hash_code(c0), c1",
                YSQLMergeScanQueryGenerator.generateIncludeEquivalence(table, 1, 2));
        YSQLTable narrow = new YSQLTable("t1", List.of(columns.get(0), columns.get(1), columns.get(4)), List.of(),
                YSQLTable.TableType.STANDARD, List.of(), false, false);
        assertThrows(IgnoreMeException.class,
                () -> YSQLMergeScanQueryGenerator.generateIncludeEquivalence(narrow, 1, 2));
        assertTrue(YSQLTableGenerator.generateHashBucketTable("t2").getExpectedErrors()
                .errorIsExpected("ERROR: cannot colocate hash partitioned index"));
    }

    @Test
    public void mergeScanOrdersByBothCollationsOfIndexedColumn() {
        YSQLTable table = new YSQLTable("t0",
                List.of(new YSQLColumn("c0", YSQLDataType.INT), new YSQLColumn("c1", YSQLDataType.TEXT),
                        new YSQLColumn("c2", YSQLDataType.TEXT), new YSQLColumn("c3", YSQLDataType.INT)),
                List.of(), YSQLTable.TableType.STANDARD, List.of(), false, false);
        String merged = "SELECT /*+IndexOnlyScan(t0 t0_coll_idx) Set(yb_enable_cbo on) Set(enable_sort off) Set(yb_enable_expression_pushdown off)*/"
                + " c1, c2, c3 FROM t0 WHERE c0 IN (0, 1) AND c2 = c1 ORDER BY c1, c2 COLLATE \"en-US-x-icu\", c3";
        assertEquals(merged, YSQLMergeScanQueryGenerator.generateCollationOrder(table, 0, 1, true));
        String sorted = YSQLMergeScanQueryGenerator.generateCollationOrder(table, 0, 1, false);
        assertEquals(merged.replace(")*/", ") Set(yb_max_merge_scan_streams 0)*/"), sorted);
        YSQLTable ints = new YSQLTable("t1", List.of(new YSQLColumn("c0", YSQLDataType.INT)), List.of(),
                YSQLTable.TableType.STANDARD, List.of(), false, false);
        assertThrows(IgnoreMeException.class,
                () -> YSQLMergeScanQueryGenerator.generateCollationOrder(ints, 0, 1, true));
        String ddl = YSQLTableGenerator.generateCollationIndexTable("t0").getQueryString();
        assertTrue(ddl.contains("ON t0 (c0 ASC, c1 ASC, c2 ASC, c2 COLLATE \"en-US-x-icu\" ASC, c3 ASC)"), ddl);
        SQLQueryAdapter seed = YSQLMergeScanQueryGenerator.generateCollationSeed(table);
        assertTrue(seed.getQueryString().startsWith("INSERT INTO t0 (c0, c1, c2, c3) SELECT g % 3, "),
                seed.getQueryString());
        assertTrue(seed.getQueryString().endsWith("WHERE NOT EXISTS (SELECT FROM t0 WHERE c2 = c1);"),
                seed.getQueryString());
        assertTrue(seed.getExpectedErrors().errorIsExpected("violates not-null constraint"));
        YSQLScanGUCOracle.assertSameOrder(List.of("a", "b"), List.of("a", "b"), merged, sorted);
        assertThrows(AssertionError.class,
                () -> YSQLScanGUCOracle.assertSameOrder(List.of("a", "b"), List.of("b", "a"), merged, sorted));
    }

    @Test
    public void setChangesXClusterConsistencyLevel() {
        YSQLGlobalState state = stateWithTables(List.of());
        state.setDbmsSpecificOptions(new YSQLOptions());
        Set<String> values = new HashSet<>();
        for (int i = 0; i < 50000 && values.size() < 3; i++) {
            String sql = YSQLSetGenerator.create(state).getQueryString();
            if (sql.contains("yb_xcluster_consistency_level=")) {
                values.add(sql.substring(sql.indexOf('=') + 1).replace(";", ""));
            }
        }
        assertEquals(Set.of("tablet", "database", "DEFAULT"), values);
    }

    private static YSQLGlobalState stateWithTables(List<YSQLTable> tables) {
        YSQLGlobalState state = new YSQLGlobalState() {
            @Override
            public YSQLSchema getSchema() {
                return new YSQLSchema(tables, "coverage");
            }
        };
        state.setRandomly(new Randomly(0));
        return state;
    }
}
