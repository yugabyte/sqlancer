package sqlancer.yugabyte.ysql.gen;

import java.util.Arrays;
import java.util.List;

import sqlancer.Randomly;
import sqlancer.common.gen.AbstractUpdateGenerator;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.yugabyte.ysql.YSQLErrors;
import sqlancer.yugabyte.ysql.YSQLGlobalState;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLColumn;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLDataType;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLTable;
import sqlancer.yugabyte.ysql.YSQLVisitor;
import sqlancer.yugabyte.ysql.ast.YSQLExpression;

public final class YSQLUpdateGenerator extends AbstractUpdateGenerator<YSQLColumn> {

    private final YSQLGlobalState globalState;
    private YSQLTable randomTable;

    private YSQLUpdateGenerator(YSQLGlobalState globalState) {
        this.globalState = globalState;
        errors.addAll(Arrays.asList("conflicting key value violates exclusion constraint",
                "reached maximum value of sequence", "violates foreign key constraint", "violates not-null constraint",
                "violates unique constraint", "out of range", "cannot cast", "must be type boolean", "is not unique",
                " bit string too long", "can only be updated to DEFAULT", "division by zero",
                "You might need to add explicit type casts.", "invalid regular expression",
                "View columns that are not columns of their base relation are not updatable"));
    }

    public static SQLQueryAdapter create(YSQLGlobalState globalState) {
        YSQLUpdateGenerator generator = new YSQLUpdateGenerator(globalState);
        generator.buildStatement();
        return new SQLQueryAdapter(generator.sb.toString(), generator.errors, true);
    }

    @Override
    public void buildStatement() {
        randomTable = globalState.getSchema().getRandomTable(YSQLTable::isInsertable);
        List<YSQLColumn> columns = randomTable.getRandomNonEmptyColumnSubset();
        sb.append("UPDATE ");
        sb.append(randomTable.getName());
        sb.append(" SET ");
        errors.add("multiple assignments to same column"); // view whose columns refer to a column in the referenced
        // table multiple times
        errors.add("new row violates check option for view");
        YSQLErrors.addCommonInsertUpdateErrors(errors);

        updateColumns(columns);
        errors.add("invalid input syntax for ");
        errors.add("operator does not exist: text = boolean");
        errors.add("violates check constraint");
        errors.add("could not determine which collation to use for string comparison");
        errors.add("but expression is of type");
        YSQLErrors.addCommonExpressionErrors(errors);
        YSQLErrors.addTransactionErrors(errors);
        YSQLErrors.addSubqueryErrors(errors);
        if (!Randomly.getBooleanWithSmallProbability()) {
            sb.append(" WHERE ");
            YSQLExpressionGenerator generator = new YSQLExpressionGenerator(globalState)
                    .setColumns(randomTable.getColumns());
            YSQLExpression where = Randomly.getBooleanWithRatherLowProbability() ? generator.generateOrmPredicate()
                    : generator.generateExpression(YSQLDataType.BOOLEAN);
            sb.append(YSQLVisitor.asString(where));
        }
        if (Randomly.getBooleanWithRatherLowProbability()) {
            // PostgreSQL 18: old.* is the row before the update, new.* after; WITH renames the aliases.
            errors.add("RETURNING must have at least one column"); // a table whose columns were all dropped
            sb.append(" RETURNING ").append(globalState.supportsReturningOldNew()
                    ? Randomly.fromOptions("*", "old.*", "new.*", "old.*, new.*", "WITH (OLD AS o, NEW AS n) o.*, n.*")
                    : "*");
        }
    }

    @Override
    protected void updateValue(YSQLColumn column) {
        if (column.isGenerated()) {
            sb.append("DEFAULT");
            return;
        }
        YSQLDataType type = column.getType();
        if (Randomly.getBooleanWithRatherLowProbability()) {
            String name = column.getName();
            switch (Randomly.fromOptions(0, 1, 2)) {
            case 0:
                sb.append(name);
                break;
            case 1:
                sb.append("COALESCE(");
                sb.append(YSQLVisitor
                        .asString(YSQLExpressionGenerator.generateConstant(globalState.getRandomly(), type)));
                sb.append(", ").append(name).append(")");
                break;
            case 2:
                sb.append("CASE WHEN ");
                sb.append(YSQLVisitor.asString(YSQLExpressionGenerator.generateExpression(globalState,
                        randomTable.getColumns(), YSQLDataType.BOOLEAN)));
                sb.append(" THEN ");
                sb.append(YSQLVisitor
                        .asString(YSQLExpressionGenerator.generateConstant(globalState.getRandomly(), type)));
                sb.append(" ELSE ").append(name).append(" END");
                break;
            default:
                throw new AssertionError();
            }
            return;
        }
        if ((type == YSQLDataType.SMALLINT || type == YSQLDataType.INT || type == YSQLDataType.BIGINT)
                && Randomly.getBooleanWithRatherLowProbability()) {
            sb.append(column.getName()).append(Randomly.fromOptions(" + 1", " - 1"));
            return;
        }
        // For special types that can't be cast from arbitrary expressions, use constants
        boolean isSpecialType = type == YSQLDataType.RANGE || type == YSQLDataType.INT4RANGE
                || type == YSQLDataType.INT8RANGE || type == YSQLDataType.NUMRANGE || type == YSQLDataType.TSRANGE
                || type == YSQLDataType.TSTZRANGE || type == YSQLDataType.DATERANGE || type == YSQLDataType.CIDR
                || type == YSQLDataType.INET || type == YSQLDataType.MACADDR || type == YSQLDataType.UUID
                || type == YSQLDataType.POINT || type == YSQLDataType.LINE || type == YSQLDataType.LSEG
                || type == YSQLDataType.BOX || type == YSQLDataType.PATH || type == YSQLDataType.POLYGON
                || type == YSQLDataType.CIRCLE;

        if (!Randomly.getBoolean() || isSpecialType) {
            YSQLExpression constant = YSQLExpressionGenerator.generateConstant(globalState.getRandomly(),
                    column.getType());
            sb.append(YSQLVisitor.asString(constant));
        } else if (Randomly.getBoolean()) {
            sb.append("DEFAULT");
        } else {
            sb.append("(");
            YSQLExpression expr = YSQLExpressionGenerator.generateExpression(globalState, randomTable.getColumns(),
                    column.getType());
            sb.append(YSQLVisitor.asString(expr));
            sb.append(")");
        }
    }

}
