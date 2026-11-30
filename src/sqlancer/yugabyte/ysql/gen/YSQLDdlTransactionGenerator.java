package sqlancer.yugabyte.ysql.gen;

import java.util.List;
import java.util.stream.Collectors;

import sqlancer.IgnoreMeException;
import sqlancer.Randomly;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.yugabyte.ysql.YSQLErrors;
import sqlancer.yugabyte.ysql.YSQLGlobalState;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLTable;

/**
 * Emits a DDL transaction block - {@code BEGIN; <one or more DDL statements>; COMMIT|ROLLBACK} - to exercise
 * YugabyteDB's "DDL transaction block" feature (the {@code yb_ddl_transaction_block_enabled} preview gflag, set at
 * server start).
 *
 * <p>
 * Without that flag YugabyteDB rejects a DDL inside a transaction with "autonomous DDL not exepcted inside a
 * transaction block", which is tolerated here so the generator stays noise-free on builds that lack the feature. With
 * the flag enabled the whole block should commit atomically, or leave no trace when it ends in ROLLBACK.
 */
public final class YSQLDdlTransactionGenerator {

    private YSQLDdlTransactionGenerator() {
    }

    public static SQLQueryAdapter create(YSQLGlobalState globalState) {
        List<YSQLTable> tables = globalState.getSchema().getDatabaseTablesWithoutViews();
        if (tables.isEmpty()) {
            throw new IgnoreMeException();
        }

        ExpectedErrors errors = new ExpectedErrors();
        YSQLErrors.addCommonTableErrors(errors);
        YSQLErrors.addCommonExpressionErrors(errors);
        YSQLErrors.addTransactionErrors(errors);
        // DDL inside a transaction block is rejected unless yb_ddl_transaction_block_enabled is set at server start.
        errors.add("not exepcted inside a transaction block"); // note: YugabyteDB message contains this typo
        errors.add("cannot run inside a transaction block");
        errors.add("DDL statement is not allowed within a transaction block");

        StringBuilder sb = new StringBuilder("BEGIN;\n");
        if (Randomly.getBoolean()) {
            // Writes to a relation created or rewritten in this block can skip intents (on by default upstream).
            sb.append("SET LOCAL yb_enable_new_relation_fastpath_write_in_txn_blocks = ")
                    .append(Randomly.fromOptions("on", "off")).append(";\n");
            errors.add("unrecognized configuration parameter");
            errors.add("invalid value for parameter");
        }
        int count = Randomly.smallNumber() + 1;
        for (int i = 0; i < count; i++) {
            SQLQueryAdapter ddl = randomDdl(globalState, tables);
            sb.append(ddl.getUnterminatedQueryString()).append(";\n");
            // Inherit each composed generator's tolerated errors - otherwise DDL-specific rejections (e.g. an index
            // expression with no default operator class) would leak out of the block as false positives.
            errors.add(ddl.getExpectedErrors());
        }
        if (Randomly.getBoolean()) {
            // Write after the DDL so the new index or rewritten table is written inside the same block.
            SQLQueryAdapter insert = YSQLInsertGenerator.insert(globalState);
            sb.append(insert.getUnterminatedQueryString()).append(";\n");
            errors.add(insert.getExpectedErrors());
            // The insert is generated from the schema read before the block, which an ALTER above may have changed.
            errors.addRegexString("column \"[^\"]+\" of relation \"[^\"]+\" does not exist");
            errors.addRegexString("relation \"[^\"]+\" does not exist");
        }
        if (Randomly.getBoolean()) {
            appendRolledBackRename(globalState, tables, sb, errors);
        }
        // Occasionally roll back to exercise DDL-transaction atomicity (the block must leave no schema change behind).
        sb.append(Randomly.getBooleanWithRatherLowProbability() ? "ROLLBACK;" : "COMMIT;");
        return new SQLQueryAdapter(sb.toString(), errors, true);
    }

    // A rename or SET SCHEMA rolled back to a savepoint changes the DocDB schema version; the write after it must not
    // use the cached version (yugabyte-db #39406).
    private static void appendRolledBackRename(YSQLGlobalState globalState, List<YSQLTable> tables, StringBuilder sb,
            ExpectedErrors errors) {
        List<YSQLTable> insertable = tables.stream().filter(YSQLTable::isInsertable).collect(Collectors.toList());
        if (insertable.isEmpty()) {
            return;
        }
        YSQLTable table = Randomly.fromList(insertable);
        sb.append("SAVEPOINT ddl_sp;\n");
        switch (Randomly.fromOptions(0, 1, 2)) {
        case 0:
            sb.append("ALTER TABLE ").append(table.getName()).append(" RENAME COLUMN ")
                    .append(table.getRandomColumn().getName()).append(" TO c_sp;\n");
            break;
        case 1:
            sb.append("ALTER TABLE ").append(table.getName()).append(" RENAME TO t_sp;\n");
            break;
        default:
            sb.append("CREATE SCHEMA IF NOT EXISTS s_sp;\nALTER TABLE ").append(table.getName())
                    .append(" SET SCHEMA s_sp;\n");
            break;
        }
        sb.append("ROLLBACK TO SAVEPOINT ddl_sp;\n");
        SQLQueryAdapter insert = YSQLInsertGenerator.insert(globalState, table);
        sb.append(insert.getUnterminatedQueryString()).append(";\n");
        errors.add(insert.getExpectedErrors());
        errors.add("already exists");
        errors.add("cannot move objects into or out of temporary schemas");
        errors.add("cannot rename inherited column");
        errors.add("cannot rename system column");
        errors.addRegexString("column \"[^\"]+\" of relation \"[^\"]+\" does not exist");
        errors.addRegexString("relation \"[^\"]+\" does not exist");
    }

    private static SQLQueryAdapter randomDdl(YSQLGlobalState globalState, List<YSQLTable> tables) {
        // ALTER TABLE and CREATE INDEX both operate on the existing schema, avoiding CREATE/DROP naming churn.
        if (Randomly.getBoolean()) {
            return YSQLIndexGenerator.generate(globalState);
        }
        return YSQLAlterTableGenerator.create(Randomly.fromList(tables), globalState);
    }
}
