package sqlancer.yugabyte.ycql.gen;

import java.util.List;
import java.util.stream.Collectors;

import sqlancer.Randomly;
import sqlancer.common.gen.AbstractDeleteGenerator;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.yugabyte.ycql.YCQLErrors;
import sqlancer.yugabyte.ycql.YCQLProvider.YCQLGlobalState;
import sqlancer.yugabyte.ycql.YCQLSchema.YCQLColumn;
import sqlancer.yugabyte.ycql.YCQLSchema.YCQLTable;
import sqlancer.yugabyte.ycql.YCQLToStringVisitor;

public final class YCQLDeleteGenerator extends AbstractDeleteGenerator {

    private final YCQLGlobalState globalState;

    private YCQLDeleteGenerator(YCQLGlobalState globalState) {
        this.globalState = globalState;
    }

    public static SQLQueryAdapter generate(YCQLGlobalState globalState) {
        return new YCQLDeleteGenerator(globalState).getStatement();
    }

    @Override
    public void buildStatement() {
        YCQLTable table = globalState.getSchema().getRandomTable(t -> !t.isView());
        appendDeleteFromTable(table.getName());
        YCQLExpressionGenerator gen = new YCQLExpressionGenerator(globalState).setColumns(table.getColumns());
        List<YCQLColumn> hashKey = table.getColumns().stream().filter(YCQLColumn::isPrimaryKey)
                .collect(Collectors.toList());
        if (!hashKey.isEmpty() && Randomly.getBoolean()) {
            appendWhereClause(partitionKeyPredicate(hashKey, gen));
        } else if (Randomly.getBoolean()) {
            appendWhereClause(YCQLToStringVisitor.asString(gen.generateExpression()));
        }
        YCQLErrors.addExpressionErrors(errors);
        errors.add("Invalid Arguments");
    }

    static String partitionKeyPredicate(List<YCQLColumn> hashKey, YCQLExpressionGenerator gen) {
        return hashKey.stream()
                .map(c -> c.getName() + " = "
                        + YCQLToStringVisitor.asString(gen.generateConstantForType(c.getType().getPrimitiveDataType())))
                .collect(Collectors.joining(" AND "));
    }

}
