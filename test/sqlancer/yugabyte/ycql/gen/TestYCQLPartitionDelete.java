package sqlancer.yugabyte.ycql.gen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import sqlancer.IgnoreMeException;
import sqlancer.MainOptions;
import sqlancer.Randomly;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.yugabyte.YugabyteBugs;
import sqlancer.yugabyte.ycql.YCQLProvider.YCQLGlobalState;
import sqlancer.yugabyte.ycql.YCQLSchema;
import sqlancer.yugabyte.ycql.YCQLSchema.YCQLColumn;
import sqlancer.yugabyte.ycql.YCQLSchema.YCQLCompositeDataType;
import sqlancer.yugabyte.ycql.YCQLSchema.YCQLDataType;
import sqlancer.yugabyte.ycql.YCQLSchema.YCQLTable;

public class TestYCQLPartitionDelete {

    @Test
    public void deleteNamesOnlyTheHashKeyOfAPartition() {
        YCQLCompositeDataType intType = new YCQLCompositeDataType(YCQLDataType.INT, 4);
        YCQLTable table = new YCQLTable("t0", List.of(new YCQLColumn("c0", intType, true, true),
                new YCQLColumn("c1", intType, true, true), new YCQLColumn("c2", intType, false, true)), false);
        YCQLGlobalState state = state(List.of(table));
        boolean partitionDelete = false;
        for (int i = 0; i < 200 && !partitionDelete; i++) {
            try {
                partitionDelete = YCQLDeleteGenerator.generate(state).getQueryString()
                        .matches("DELETE FROM t0 WHERE c0 = -?\\d+ AND c1 = -?\\d+;");
            } catch (IgnoreMeException ignored) {
                // The generic WHERE branch may reject an expression.
            }
        }
        assertTrue(partitionDelete, "no DELETE restricted to the hash key was generated");
    }

    @Test
    public void tablesCanEnableTransactionsForSecondaryIndexes() {
        YCQLGlobalState state = state(List.of());
        boolean transactional = false;
        for (int i = 0; i < 200 && !transactional; i++) {
            transactional = new YCQLTableGenerator().getQuery(state).getQueryString()
                    .contains(") WITH transactions = { 'enabled' : true }");
        }
        assertTrue(transactional, "no transactional table was generated");
    }

    @Test
    public void partialIndexPredicateNamesAColumnWhileBug8702Holds() {
        YCQLCompositeDataType intType = new YCQLCompositeDataType(YCQLDataType.INT, 4);
        YCQLTable table = new YCQLTable("t0",
                List.of(new YCQLColumn("c0", intType, true, true), new YCQLColumn("c1", intType, false, true)), false);
        table.getColumns().forEach(c -> c.setTable(table));
        YCQLGlobalState state = state(List.of(table));
        boolean saved = YugabyteBugs.bug8702;
        try {
            YugabyteBugs.bug8702 = true;
            int predicates = 0;
            for (int i = 0; i < 300; i++) {
                SQLQueryAdapter q = indexQuery(state);
                if (q != null && q.getQueryString().contains(" WHERE ")) {
                    assertTrue(q.getQueryString().contains("t0."), q.getQueryString());
                    predicates++;
                    assertFalse(q.getQueryString().matches(".*\\)(AND|OR)\\(.*"), q.getQueryString());
                }
            }
            assertTrue(predicates > 0, "no partial index was generated");
            YugabyteBugs.bug8702 = false;
            boolean constantPredicate = false;
            for (int i = 0; i < 300 && !constantPredicate; i++) {
                SQLQueryAdapter q = indexQuery(state);
                constantPredicate = q != null && q.getQueryString().contains(" WHERE ")
                        && !q.getQueryString().contains("t0.");
            }
            assertTrue(constantPredicate, "no column-free predicate was generated with the flag off");
        } finally {
            YugabyteBugs.bug8702 = saved;
        }
        SQLQueryAdapter q = YCQLIndexGenerator.getQuery(state);
        assertTrue(q.getExpectedErrors().errorIsExpected("Duplicate Object. Object 'ks.i1' already exists"));
        assertTrue(q.getExpectedErrors().errorIsExpected("Datatype Mismatch"));
        assertFalse(
                q.getExpectedErrors().errorIsExpected("Execution Error. Internal error: illegal or unknown operator"));
    }

    @Test
    public void writesExpectUniqueIndexViolations() {
        YCQLCompositeDataType intType = new YCQLCompositeDataType(YCQLDataType.INT, 4);
        YCQLTable table = new YCQLTable("t0",
                List.of(new YCQLColumn("c0", intType, true, true), new YCQLColumn("c1", intType, false, true)), false);
        table.getColumns().forEach(c -> c.setTable(table));
        YCQLGlobalState state = state(List.of(table));
        String error = "Execution Error. Duplicate value disallowed by unique index i0";
        assertTrue(YCQLInsertGenerator.getQuery(state).getExpectedErrors().errorIsExpected(error));
        SQLQueryAdapter update = null;
        for (int i = 0; i < 200 && update == null; i++) {
            try {
                update = YCQLUpdateGenerator.getQuery(state);
            } catch (IgnoreMeException ignored) {
                // The SET or WHERE expression may be rejected.
            }
        }
        assertTrue(update.getExpectedErrors().errorIsExpected(error));
    }

    private static SQLQueryAdapter indexQuery(YCQLGlobalState state) {
        try {
            return YCQLIndexGenerator.getQuery(state);
        } catch (IgnoreMeException e) {
            return null;
        }
    }

    private static YCQLGlobalState state(List<YCQLTable> tables) {
        YCQLGlobalState state = new YCQLGlobalState() {
            @Override
            public YCQLSchema getSchema() {
                return new YCQLSchema(tables);
            }
        };
        state.setRandomly(new Randomly(0));
        state.setMainOptions(new MainOptions());
        return state;
    }
}
