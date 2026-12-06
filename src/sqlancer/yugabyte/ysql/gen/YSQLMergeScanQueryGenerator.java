package sqlancer.yugabyte.ysql.gen;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import sqlancer.IgnoreMeException;
import sqlancer.Randomly;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.yugabyte.ysql.YSQLErrors;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLColumn;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLDataType;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLTable;

public final class YSQLMergeScanQueryGenerator {

    public static final String ICU_COLLATION = "en-US-x-icu";

    public enum Wrapper {
        SUBQUERY, CTE, MATERIALIZED_CTE, UNION_ALL
    }

    private YSQLMergeScanQueryGenerator() {
    }

    public static boolean isCandidate(YSQLTable table) {
        return !table.isView() && !table.isMaterializedView() && table.getColumns().size() >= 3
                && table.getColumns().stream().allMatch(c -> c.getType() == YSQLDataType.INT)
                && table.getColumns().stream().filter(YSQLColumn::isGenerated)
                        .anyMatch(c -> c.getGenerationExpression().contains("yb_hash_code("));
    }

    public static String includeIndexName(String tableName) {
        return tableName + "_hc_idx";
    }

    public static String collationIndexName(String tableName) {
        return tableName + "_coll_idx";
    }

    public static boolean isCollationCandidate(YSQLTable table) {
        List<YSQLDataType> types = table.getColumns().stream().map(YSQLColumn::getType).collect(Collectors.toList());
        return !table.isView() && !table.isMaterializedView()
                && types.equals(List.of(YSQLDataType.INT, YSQLDataType.TEXT, YSQLDataType.TEXT, YSQLDataType.INT));
    }

    public static SQLQueryAdapter generateCollationSeed(YSQLTable table) {
        if (!isCollationCandidate(table)) {
            throw new IgnoreMeException();
        }
        List<String> c = table.getColumns().stream().map(YSQLColumn::getName).collect(Collectors.toList());
        ExpectedErrors errors = new ExpectedErrors();
        YSQLErrors.addCommonInsertUpdateErrors(errors);
        YSQLErrors.addTransactionErrors(errors);
        errors.add("violates not-null constraint");
        errors.add("violates foreign key constraint");
        return new SQLQueryAdapter("INSERT INTO " + table.getName() + " (" + String.join(", ", c)
                + ") SELECT g % 3, (ARRAY['x', 'Y', 'a', 'B'])[1 + g % 4], (ARRAY['x', 'Y', 'a', 'B'])[1 + g / 4 % 4], g"
                + " FROM generate_series(0, 47) g WHERE NOT EXISTS (SELECT FROM " + table.getName() + " WHERE "
                + c.get(2) + " = " + c.get(1) + ")", errors);
    }

    // The index from generateCollationIndexTable holds c2 in two collations. c2 = c1 makes the first of them
    // redundant as a sort key, so the merge must sort on the second (yugabyte-db #38181).
    public static String generateCollationOrder(YSQLTable table, long first, long second, boolean mergeScan) {
        if (!isCollationCandidate(table)) {
            throw new IgnoreMeException();
        }
        String t = table.getName();
        List<String> c = table.getColumns().stream().map(YSQLColumn::getName).collect(Collectors.toList());
        return "SELECT /*+IndexOnlyScan(" + t + " " + collationIndexName(t)
                + ") Set(yb_enable_cbo on) Set(enable_sort off) Set(yb_enable_expression_pushdown off)"
                + (mergeScan ? "" : " Set(yb_max_merge_scan_streams 0)") + "*/ " + c.get(1) + ", " + c.get(2) + ", "
                + c.get(3) + " FROM " + t + " WHERE " + c.get(0) + " IN (" + first + ", " + second + ") AND " + c.get(2)
                + " = " + c.get(1) + " ORDER BY " + c.get(1) + ", " + c.get(2) + " COLLATE \"" + ICU_COLLATION + "\", "
                + c.get(3);
    }

    public static String generate(YSQLTable table) {
        if (table.getColumns().size() >= 4 && Randomly.getBooleanWithRatherLowProbability()) {
            return generateIncludeEquivalence(table, Randomly.getNotCachedInteger(-5, 5),
                    Randomly.getNotCachedInteger(-5, 5));
        }
        return generate(table, Randomly.fromOptions(Wrapper.values()), Randomly.getBoolean(), Randomly.getBoolean(),
                Randomly.getNotCachedInteger(1, 20), Randomly.getNotCachedInteger(0, 5));
    }

    // yb_hash_code(c0) = c3 puts the INCLUDE column c3 of the index from generateHashBucketTable into the equivalence
    // class of the yb_hash_code(c0) sort key; merge scan must not pick it as a sort column (yugabyte-db #39188).
    public static String generateIncludeEquivalence(YSQLTable table, long first, long second) {
        if (!isCandidate(table) || table.getColumns().size() < 4) {
            throw new IgnoreMeException();
        }
        String t = table.getName();
        String h = table.getColumns().get(0).getName();
        String r = table.getColumns().get(1).getName();
        String c = table.getColumns().get(3).getName();
        return "SELECT /*+IndexOnlyScan(" + t + " " + includeIndexName(t) + ")*/ " + h + ", " + r + ", " + c + " FROM "
                + t + " WHERE " + h + " IN (" + first + ", " + second + ") AND yb_hash_code(" + h + ") = " + c
                + " ORDER BY yb_hash_code(" + h + "), " + r;
    }

    public static String generate(YSQLTable table, Wrapper wrapper, boolean wide, boolean descending, long limit,
            long offset) {
        if (!isCandidate(table)) {
            throw new IgnoreMeException();
        }
        List<YSQLColumn> columns = table.getColumns();
        List<YSQLColumn> order = new ArrayList<>(columns);
        // Start after the hash input, so ordering can merge streams of the range primary key.
        order.remove(0);
        order.add(columns.get(0));
        String direction = descending ? " DESC NULLS LAST" : " ASC NULLS FIRST";
        String ordering = order.stream().map(c -> c.getName() + direction).collect(Collectors.joining(", "));
        List<String> projection = new ArrayList<>();
        int count = wide ? columns.size() : 2;
        for (int i = 0; i < count; i++) {
            projection.add(columns.get(i % (columns.size() - 1)).getName() + " AS s" + i);
        }
        // Ordering every column makes LIMIT/OFFSET deterministic, including ties across buckets.
        String inner = "SELECT " + String.join(", ", projection) + " FROM " + table.getName() + " ORDER BY " + ordering
                + " LIMIT " + limit + " OFFSET " + offset;
        switch (wrapper) {
        case SUBQUERY:
            return "SELECT * FROM (" + inner + ") AS sq";
        case CTE:
            return "WITH sq AS (" + inner + ") SELECT * FROM sq";
        case MATERIALIZED_CTE:
            return "WITH sq AS MATERIALIZED (" + inner + ") SELECT * FROM sq";
        case UNION_ALL:
            return "SELECT * FROM ((" + inner + ") UNION ALL (" + inner + ")) AS sq";
        default:
            throw new AssertionError(wrapper);
        }
    }
}
