package sqlancer.yugabyte.ysql.gen;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import sqlancer.Randomly;
import sqlancer.common.DBMSCommon;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.common.schema.AbstractTableColumn;
import sqlancer.yugabyte.ysql.YSQLErrors;
import sqlancer.yugabyte.ysql.YSQLGlobalState;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLColumn;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLDataType;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLIndex;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLTable;
import sqlancer.yugabyte.ysql.YSQLVisitor;
import sqlancer.yugabyte.ysql.ast.YSQLExpression;

public final class YSQLIndexGenerator {

    private YSQLIndexGenerator() {
    }

    public static SQLQueryAdapter generate(YSQLGlobalState globalState) {
        ExpectedErrors errors = new ExpectedErrors();
        // A session default_tablespace set by the SET action, on an index of a partitioned table.
        errors.add("cannot specify default tablespace for partitioned relations");
        StringBuilder sb = new StringBuilder();
        sb.append("CREATE");
        boolean isUnique = Randomly.getBoolean();
        if (isUnique) {
            sb.append(" UNIQUE");
        }
        sb.append(" INDEX ");
        YSQLTable randomTable = globalState.getSchema().getRandomTable(t -> !t.isView()); // TODO: materialized
        // views
        String indexName = getNewIndexName(randomTable);
        sb.append(indexName);
        sb.append(" ON ");
        if (Randomly.getBoolean()) {
            sb.append("ONLY ");
        }
        sb.append(randomTable.getName());
        IndexType method;
        if (Randomly.getBoolean()) {
            sb.append(" USING ");
            if (globalState.isPgCompatible()) {
                IndexType[] pgTypes = Arrays.stream(IndexType.values())
                        .filter(t -> t != IndexType.LSM && t != IndexType.HASH).toArray(IndexType[]::new);
                method = Randomly.fromOptions(pgTypes);
            } else {
                method = Randomly.fromOptions(IndexType.values());
            }
            sb.append(method);
        } else {
            method = IndexType.BTREE;
        }

        sb.append("(");
        if (method == IndexType.HASH) {
            sb.append(randomTable.getRandomColumn().getName());
        } else {
            for (int i = 0; i < Randomly.smallNumber() + 1; i++) {
                if (i != 0) {
                    sb.append(", ");
                }
                if (Randomly.getBooleanWithRatherLowProbability()) {
                    sb.append("(").append(wholeRowPredicate(randomTable)).append(")");
                } else if (Randomly.getBoolean()) {
                    sb.append(randomTable.getRandomColumn().getName());
                } else {
                    sb.append("(");
                    YSQLExpression expression = YSQLExpressionGenerator.generateExpression(globalState,
                            randomTable.getColumns());
                    sb.append(YSQLVisitor.asString(expression));
                    sb.append(")");
                }

                if (Randomly.getBooleanWithRatherLowProbability()) {
                    sb.append(" ");
                    sb.append(globalState.getRandomOpclass());
                    errors.add("does not accept");
                    errors.add("does not exist for access method");
                    errors.add("could not use operator class");
                }
                if (Randomly.getBoolean()) {
                    sb.append(" ");
                    sb.append(Randomly.fromOptions("ASC", "DESC"));
                }
                if (Randomly.getBooleanWithRatherLowProbability()) {
                    sb.append(" NULLS ");
                    sb.append(Randomly.fromOptions("FIRST", "LAST"));
                }
            }
        }

        sb.append(")");

        // PostgreSQL 15 feature: NULLS NOT DISTINCT for unique indexes
        boolean hasNullsNotDistinct = isUnique && Randomly.getBoolean();
        if (hasNullsNotDistinct) {
            sb.append(" NULLS NOT DISTINCT");
        }

        // YugabyteDB doesn't support NULLS NOT DISTINCT with INCLUDE clause
        // Also, GIN and HASH indexes don't support INCLUDE at all
        if (Randomly.getBoolean() && method != IndexType.HASH && method != IndexType.GIN && !hasNullsNotDistinct) {
            sb.append(" INCLUDE(");
            List<YSQLColumn> columns = randomTable.getRandomNonEmptyColumnSubset();
            sb.append(columns.stream().map(AbstractTableColumn::getName).collect(Collectors.joining(", ")));
            sb.append(")");
        }
        if (Randomly.getBoolean()) {
            sb.append(" WHERE ");
            if (Randomly.getBooleanWithRatherLowProbability()) {
                sb.append(wholeRowPredicate(randomTable));
            } else {
                YSQLExpression expr = new YSQLExpressionGenerator(globalState).setColumns(randomTable.getColumns())
                        .setGlobalState(globalState).generateExpression(YSQLDataType.BOOLEAN);
                sb.append(YSQLVisitor.asString(expr));
            }
        }
        errors.add("already contains data"); // CONCURRENT INDEX failed
        errors.add("You might need to add explicit type casts");
        errors.add("only supported for indexes using Yugabyte storage");
        errors.add("INDEX on column of type");
        errors.add("collations are not supported"); // TODO check
        errors.add("because it has pending trigger events");
        errors.add("duplicate key value violates unique constraint");
        errors.add("could not determine which collation to use for");
        errors.add("index method \"gist\" not supported yet");
        errors.add("is duplicated");
        errors.add("already exists");
        errors.add("could not create unique index");
        errors.add("has no default operator class");
        errors.add("does not support");
        errors.add("cannot cast");
        errors.add("unsupported UNIQUE constraint with partition key definition");
        errors.add("insufficient columns in UNIQUE constraint definition");
        errors.add("invalid input syntax for");
        errors.add("must be type ");
        errors.add("integer out of range");
        errors.add("division by zero");
        errors.add("out of range");
        errors.add("functions in index predicate must be marked IMMUTABLE");
        errors.add("functions in index expression must be marked IMMUTABLE");
        errors.add("result of range difference would not be contiguous");
        errors.add("which is part of the partition key");
        errors.add("cannot use subquery in index predicate");
        errors.add("cannot use subquery in index expression");
        YSQLErrors.addCommonExpressionErrors(errors);
        YSQLErrors.addTransactionErrors(errors);
        YSQLErrors.addSubqueryErrors(errors);
        return new SQLQueryAdapter(sb.toString(), errors);
    }

    // The index build scan has to fetch every column for a whole-row reference (YB #35808).
    private static String wholeRowPredicate(YSQLTable table) {
        String row = table.getName();
        String column = table.getRandomColumn().getName();
        return Randomly.fromOptions(row + " IS NOT NULL", row + " IS NULL", "NOT (" + row + " IS NULL)",
                row + " IS DISTINCT FROM NULL", "(" + row + ")." + column + " IS NOT NULL");
    }

    private static String getNewIndexName(YSQLTable randomTable) {
        List<YSQLIndex> indexes = randomTable.getIndexes();
        int indexI = 0;
        while (true) {
            String indexName = DBMSCommon.createIndexName(indexI++);
            if (indexes.stream().noneMatch(i -> i.getIndexName().equals(indexName))) {
                return indexName;
            }
        }
    }

    public enum IndexType {
        BTREE, HASH, GIST, GIN, LSM
    }

}
