package sqlancer.yugabyte.ysql.oracle;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import sqlancer.ComparatorHelper;
import sqlancer.IgnoreMeException;
import sqlancer.Randomly;
import sqlancer.common.oracle.TestOracle;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.yugabyte.YugabyteBugs;
import sqlancer.yugabyte.ysql.YSQLErrors;
import sqlancer.yugabyte.ysql.YSQLGlobalState;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLColumn;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLDataType;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLTable;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLTables;
import sqlancer.yugabyte.ysql.YSQLVisitor;
import sqlancer.yugabyte.ysql.ast.YSQLColumnValue;
import sqlancer.yugabyte.ysql.ast.YSQLExpression;
import sqlancer.yugabyte.ysql.ast.YSQLSelect;
import sqlancer.yugabyte.ysql.gen.YSQLCatalogNames;
import sqlancer.yugabyte.ysql.gen.YSQLExpressionGenerator;
import sqlancer.yugabyte.ysql.gen.YSQLMergeScanQueryGenerator;
import sqlancer.yugabyte.ysql.gen.YSQLStorageProbeGenerator;

/**
 * Differential oracle that runs the same query twice, the second time with a result-preserving YugabyteDB planner GUC
 * flipped to a non-default value (scan-method, join-method, and DocDB pushdown toggles). These GUCs only change the
 * physical plan, never the logical result, so both runs must return identical (unordered) result sets. A mismatch
 * indicates a planner / pushdown wrong-results bug - the class of bug that has historically shipped in YugabyteDB's
 * batched-nested-loop join and bitmap-scan paths. With small probability a check instead verifies that a parallel scan
 * inside a plpgsql function sees the transaction's own inserts (checkParallelOwnWrites), and with rather low
 * probability that aggregates pushed down to DocDB match the same aggregates computed in the query layer
 * (checkAggregatePushdown).
 */
public class YSQLScanGUCOracle implements TestOracle<YSQLGlobalState> {

    /**
     * Each entry is a set of {@code param=value} assignments applied together (e.g. YB bitmap scan needs both the YB
     * and the stock PostgreSQL toggle). All defaults below are result-preserving plan-only knobs.
     */
    static final String SKIP_BINDING_SCAN_KEYS = "yb_test_skip_binding_scan_keys=on";
    static final String HASH_COLUMN_LISTS_OFF = "yb_push_hash_column_lists_to_docdb=off";

    private static final String[][] GUC_FLIPS = { //
            { "yb_enable_bitmapscan=true", "enable_bitmapscan=true" }, //
            { "enable_seqscan=off" }, //
            { "enable_indexscan=off", "enable_indexonlyscan=off" }, //
            { "enable_hashjoin=off" }, //
            { "enable_mergejoin=off" }, //
            { "enable_nestloop=off" }, //
            { "enable_material=off" }, //
            { "yb_enable_batchednl=off" }, //
            { "yb_prefer_bnl=off" }, //
            { "yb_bnl_batch_size=1" }, //
            { "yb_enable_expression_pushdown=off" }, //
            { "yb_enable_distinct_pushdown=off" }, //
            { "yb_enable_index_aggregate_pushdown=off" }, //
            { "yb_enable_hash_batch_in=off" }, //
            { "yb_enable_saop_pushdown=off" }, //
            { "yb_enable_sequence_pushdown=off" }, //
            { "yb_pushdown_strict_inequality=off" }, //
            { "yb_pushdown_is_not_null=off" }, //
            { "yb_bypass_cond_recheck=off" }, //
            // Force parallel scans: zero the cost thresholds and grant workers so the planner picks a parallel plan.
            // Parallelism only changes the physical plan, so results must match the serial run. Targets the parallel
            // range / colocated / append scan paths.
            { "max_parallel_workers_per_gather=2", "parallel_setup_cost=0", "parallel_tuple_cost=0",
                    "min_parallel_table_scan_size=0", "min_parallel_index_scan_size=0", "yb_parallel_range_rows=1",
                    "yb_enable_parallel_scan_range_sharded=on", "yb_enable_parallel_scan_colocated=on",
                    "yb_enable_parallel_scan_hash_sharded=on" }, //
            { "max_parallel_workers_per_gather=2", "parallel_setup_cost=0", "min_parallel_table_scan_size=0",
                    "yb_parallel_range_rows=1", "yb_enable_parallel_append=on" }, //
            { "max_parallel_workers_per_gather=2", "parallel_setup_cost=0", "min_parallel_table_scan_size=0",
                    "yb_parallel_range_rows=1", "parallel_leader_participation=off" }, //
            // Shrink the DocDB fetch batch so multi-roundtrip paging is exercised; row count must be unaffected.
            { "yb_fetch_row_limit=1" }, //
            { "yb_fetch_row_limit=0", "yb_fetch_size_limit=1024" }, //
            // Parallel workers page with their own limits (YB #33106).
            { "max_parallel_workers_per_gather=2", "parallel_setup_cost=0", "parallel_tuple_cost=0",
                    "min_parallel_table_scan_size=0", "yb_parallel_range_rows=1",
                    "yb_enable_parallel_scan_hash_sharded=on", "yb_parallel_fetch_row_limit=1" }, //
            { "max_parallel_workers_per_gather=2", "parallel_setup_cost=0", "parallel_tuple_cost=0",
                    "min_parallel_table_scan_size=0", "yb_parallel_range_rows=1",
                    "yb_enable_parallel_scan_range_sharded=on", "yb_parallel_fetch_row_limit=0",
                    "yb_parallel_fetch_size_limit=1" }, //
            // Hash column IN lists are sent to DocDB as column lists (YB #31618, #41701).
            { HASH_COLUMN_LISTS_OFF }, //
            // Cost-model / statistics toggles change plan choice only.
            { "yb_enable_base_scans_cost_model=on" }, //
            { "yb_enable_optimizer_statistics=on" }, //
            // Cost-based optimizer master switch - flip both ways; picks different plans, same results.
            { "yb_enable_cbo=on" }, //
            { "yb_enable_cbo=off" }, //
            // Batched-nested-loop internals (hashing / first-batch optimization) - plan detail only.
            { "yb_bnl_enable_hashing=off" }, //
            { "yb_bnl_optimize_first_batch=off" }, //
            // Planner derivations: advanced index-cond folding, equivalence-class equalities, derived scalar-array ops.
            // These add/remove logically-implied quals and index conditions, so the result set must be unchanged.
            { "yb_enable_advanced_index_cond_fold=off" }, //
            { "yb_enable_derived_equalities=off" }, //
            { "yb_enable_derived_saops=off" }, //
            { "yb_enable_geolocation_costing=off" }, //
            // Newer (2025-2026) planner/executor knobs. All are plan- or estimate-only: mixed-mode pushdown, index-only
            // PK decoding, column-statistics prefetch, legacy row-count estimation, and the LSM merge-scan / SAOP-merge
            // stream limits (the merge-scan path has a recent wrong-results history, e.g. YB #31200 / #30943). Each is
            // flipped away from its shipped default.
            { "yb_mixed_mode_expression_pushdown=off" }, //
            { "yb_mixed_mode_saop_pushdown=on" }, //
            { "yb_enable_primary_key_decode_from_index=on" }, //
            { "yb_prefetch_column_statistics=off" }, //
            { "yb_ignore_bool_cond_for_legacy_estimate=on" }, //
            { "yb_max_merge_scan_streams=1" }, //
            { "yb_max_saop_merge_streams=1" }, //
            // Cost / parallel-split knobs that only steer plan choice, never the row set: a high network-fetch cost,
            // a tiny parallel range size (more, smaller DocDB scan ranges), and the cluster-config geolocation
            // costing source.
            { "yb_network_fetch_cost=1000000" }, //
            { "yb_parallel_range_size=1024" }, //
            { "yb_use_cluster_config_for_geolocation_costing=on" }, //
            // New in yugabyte-db master (Aug-Sep 2026). Each is a QUERY_TUNING_* result-preserving knob (plan or
            // internal-RPC choice, never the row set), flipped to its non-default state.
            { "yb_enable_index_backfill_scan_optimization=off" }, // recently default-on (YB #33649)
            { "yb_disable_parallel_query_in_ddl=on" }, //
            { "yb_enable_parallel_scan_system=on" }, //
            { "yb_plpgsql_disable_prefetch_in_for_query=on" }, //
            // Leave every scan key unbound so DocDB returns all rows and PostgreSQL rechecks them (the path an
            // out-of-range integer key takes, YB #34277), and drop DocKey lower/upper bounds on hash-sharded scans.
            { SKIP_BINDING_SCAN_KEYS }, //
            { "yb_allow_dockey_bounds=off" }, //
            // Scan every partition, so a DEFAULT or bounded partition that pruning wrongly skips shows its rows (YB
            // #36208, #36209 on multi-column RANGE partitions).
            { "enable_partition_pruning=off" }, //
    };

    // PostgreSQL 18 planner switches (plan-only, result-preserving), used in PostgreSQL-compatible mode (AMP)
    // together with the flips above that set no yb_ parameter.
    private static final String[][] PG_GUC_FLIPS = { //
            { "enable_hashagg=off" }, //
            { "enable_sort=off" }, //
            { "enable_incremental_sort=off" }, //
            { "enable_memoize=off" }, //
            { "enable_gathermerge=off" }, //
            { "enable_presorted_aggregate=off" }, //
            { "enable_group_by_reordering=off" }, //
            { "enable_distinct_reordering=off" }, //
            { "enable_self_join_elimination=off" }, //
            { "enable_partitionwise_join=on", "enable_partitionwise_aggregate=on" }, //
            { "enable_tidscan=off" }, //
            { "enable_async_append=off" }, //
            { "debug_parallel_query=on" }, //
            { "max_parallel_workers_per_gather=4", "parallel_setup_cost=0", "parallel_tuple_cost=0",
                    "min_parallel_table_scan_size=0", "min_parallel_index_scan_size=0" }, //
            { "max_parallel_workers_per_gather=4", "parallel_setup_cost=0", "parallel_tuple_cost=0",
                    "enable_parallel_hash=off", "enable_parallel_append=off" }, //
            { "jit=on", "jit_above_cost=0", "jit_inline_above_cost=0", "jit_optimize_above_cost=0" }, //
            { "random_page_cost=1000" }, //
            { "cpu_tuple_cost=100" }, //
            { "join_collapse_limit=1", "from_collapse_limit=1" }, //
            { "geqo_threshold=2" }, //
            // Memory and I/O: spills to disk, read combining and prefetch depth change the storage reads, not the
            // result. yb_amp.* is AMP's prefetch ring (a harmless placeholder setting on plain PostgreSQL).
            { "work_mem='64kB'" }, //
            { "work_mem='64kB'", "hash_mem_multiplier=1", "enable_sort=off" }, //
            { "io_combine_limit=1" }, //
            { "effective_io_concurrency=0" }, //
            { "effective_io_concurrency=1000", "maintenance_io_concurrency=1000" }, //
            { "yb_amp.readahead_buffer_size=16" }, //
            { "yb_amp.readahead_buffer_size=1024", "effective_io_concurrency=64", "io_combine_limit=32" }, //
    };

    // Types whose equal values always print the same, so grouping and min/max cannot pick a differently printed
    // representative per plan (unlike 1.0 vs 1.00, -0 vs 0 or '1 day' vs '24 hours').
    private static final EnumSet<YSQLDataType> EXACT_TYPES = EnumSet.of(YSQLDataType.SMALLINT, YSQLDataType.INT,
            YSQLDataType.BIGINT, YSQLDataType.TEXT, YSQLDataType.VARCHAR, YSQLDataType.CHAR, YSQLDataType.DATE,
            YSQLDataType.TIME, YSQLDataType.TIMESTAMP, YSQLDataType.TIMESTAMPTZ, YSQLDataType.BOOLEAN,
            YSQLDataType.UUID, YSQLDataType.BYTEA, YSQLDataType.MONEY);
    private static final EnumSet<YSQLDataType> INTEGER_TYPES = EnumSet.of(YSQLDataType.SMALLINT, YSQLDataType.INT,
            YSQLDataType.BIGINT);
    private static final String UNIQUE_KEYS = "SELECT c.relname || chr(1) || a.attname FROM pg_index i"
            + " JOIN pg_class c ON c.oid = i.indrelid"
            + " JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = i.indkey[0]"
            + " WHERE i.indisunique AND i.indnatts = 1 AND i.indpred IS NULL AND i.indexprs IS NULL AND i.indisvalid"
            + " AND c.relkind IN ('r', 'p') AND c.relnamespace = 'public'::regnamespace";

    // An index led by an integer HASH column: relation, hash column, and the next ASC/DESC key column if any.
    private static final String HASH_RANGE_KEYS = "SELECT c.relname || chr(1) || h.attname || chr(1)"
            + " || coalesce(r.attname, h.attname) FROM pg_index i JOIN pg_class c ON c.oid = i.indrelid"
            + " JOIN pg_attribute h ON h.attrelid = i.indrelid AND h.attnum = i.indkey[0]"
            + " LEFT JOIN pg_attribute r ON r.attrelid = i.indrelid AND r.attnum = i.indkey[1]"
            + " AND i.indnkeyatts >= 2 AND i.indoption[1] & 4 = 0"
            + " WHERE i.indoption[0] & 4 <> 0 AND i.indpred IS NULL AND i.indexprs IS NULL AND i.indisvalid"
            + " AND h.atttypid IN ('int2'::regtype, 'int4'::regtype, 'int8'::regtype)"
            + " AND c.relkind IN ('r', 'm') AND c.relnamespace = 'public'::regnamespace";

    static final int OWN_WRITES_ROWS = 1000;
    private static final int OWN_WRITES_TIMEOUT_MS = 20000;

    private final YSQLGlobalState state;
    private boolean bufferCacheCanBeDropped = true;
    private final ExpectedErrors errors = new ExpectedErrors();
    private final ExpectedErrors gucErrors = gucExpectedErrors();

    public YSQLScanGUCOracle(YSQLGlobalState globalState) {
        this.state = globalState;
        YSQLErrors.addCommonExpressionErrors(errors);
        YSQLErrors.addCommonFetchErrors(errors);
        YSQLErrors.addTransactionErrors(errors);
        YSQLErrors.addSubqueryErrors(errors);
    }

    // YugabyteDB mode uses all flips; PostgreSQL-compatible mode drops every flip that sets a yb_ parameter (it would
    // only raise "unrecognized configuration parameter") and adds the PostgreSQL-only ones.
    static List<String[]> flipsFor(String[][] flips, String[][] pgOnlyFlips, boolean pgCompatible) {
        if (!pgCompatible) {
            if (!YugabyteBugs.bugPrimaryKeyDecodeFromIndexReturnsKeyBytes) {
                return Arrays.asList(flips);
            }
            return Arrays.stream(flips)
                    .filter(flip -> Arrays.stream(flip)
                            .noneMatch(assignment -> assignment.startsWith("yb_enable_primary_key_decode_from_index")))
                    .collect(Collectors.toList());
        }
        List<String[]> result = Arrays.stream(flips)
                .filter(flip -> Arrays.stream(flip).noneMatch(assignment -> assignment.startsWith("yb_")))
                .collect(Collectors.toCollection(ArrayList::new));
        result.addAll(Arrays.asList(pgOnlyFlips));
        return result;
    }

    private static ExpectedErrors gucExpectedErrors() {
        ExpectedErrors errors = new ExpectedErrors();
        errors.add("unrecognized configuration parameter");
        errors.add("invalid value for parameter");
        errors.add("cannot be changed");
        errors.add("permission denied");
        errors.add("must be superuser");
        return errors;
    }

    @Override
    public void check() throws SQLException {
        if (Randomly.getBooleanWithSmallProbability()) {
            checkParallelOwnWrites();
            return;
        }
        if (!state.isPgCompatible() && Randomly.getBooleanWithRatherLowProbability()) {
            checkAggregatePushdown();
            return;
        }
        List<YSQLTable> collationTables = state.getSchema().getDatabaseTables().stream()
                .filter(YSQLMergeScanQueryGenerator::isCollationCandidate).collect(Collectors.toList());
        if (!state.isPgCompatible() && !YugabyteBugs.bugMergeScanSortsOnWrongCollationColumn
                && state.getIcuCollations().contains(YSQLMergeScanQueryGenerator.ICU_COLLATION)
                && !collationTables.isEmpty() && Randomly.getBoolean()) {
            checkMergeScanCollationOrder(Randomly.fromList(collationTables));
            return;
        }
        YSQLTables targetTables = state.getSchema().getRandomTableNonEmptyTables();
        List<YSQLColumn> columns = targetTables.getColumns();
        YSQLExpressionGenerator gen = new YSQLExpressionGenerator(state).setColumns(columns);

        YSQLSelect select = new YSQLSelect();
        // Plain comma-joined tables only - no LATERAL/join clauses, which are unnecessary here and can render to
        // invalid SQL. The GUC flip is what we are exercising, not the join shape.
        select.setFromList(targetTables.getTables().stream()
                .map(t -> new YSQLSelect.YSQLFromTable(t, Randomly.getBoolean())).collect(Collectors.toList()));
        List<YSQLExpression> fetchColumns = Randomly.nonEmptySubset(columns).stream()
                .map(c -> (YSQLExpression) new YSQLColumnValue(c, null)).collect(Collectors.toList());
        select.setFetchColumns(fetchColumns);
        select.setSelectType(Randomly.getBoolean() ? YSQLSelect.SelectType.ALL : YSQLSelect.SelectType.DISTINCT);
        if (Randomly.getBoolean()) {
            select.setWhereClause(gen.generateExpression(0, YSQLDataType.BOOLEAN));
        }
        String queryString = YSQLVisitor.asString(select);
        List<YSQLTable> bucketTables = state.getSchema().getDatabaseTables().stream()
                .filter(YSQLMergeScanQueryGenerator::isCandidate).collect(Collectors.toList());
        if (!state.isPgCompatible() && !bucketTables.isEmpty() && Randomly.getBoolean()) {
            queryString = YSQLMergeScanQueryGenerator.generate(Randomly.fromList(bucketTables));
        }
        if (!state.isPgCompatible() && Randomly.getBooleanWithRatherLowProbability()) {
            queryString = distinctJoinQuery(targetTables.getTables());
        }
        if (state.isPgCompatible() && Randomly.getBoolean()) {
            queryString = pgShapedQuery(targetTables.getTables());
        }
        boolean hashInList = !state.isPgCompatible() && Randomly.getBooleanWithRatherLowProbability();
        if (hashInList) {
            queryString = hashInListQuery();
        }

        capturePlan(queryString, "default");
        YSQLResultSizeGuard.skipIfTooLarge(queryString, errors, state);
        List<String> defaultResult = ComparatorHelper.getResultSetAllColumnsAsString(queryString, errors, state);

        String[] flip = hashInList && Randomly.getBoolean() ? new String[] { HASH_COLUMN_LISTS_OFF }
                : Randomly.fromList(flipsForQuery(flipsFor(GUC_FLIPS, PG_GUC_FLIPS, state.isPgCompatible()),
                        queryString, bucketTables));
        List<String> flippedResult;
        try {
            applyGuc(flip, true);
            capturePlan(queryString, String.join(", ", flip));
            dropBufferCache();
            flippedResult = ComparatorHelper.getResultSetAllColumnsAsString(queryString, errors, state);
        } finally {
            applyGuc(flip, false);
        }

        List<String> combined = new ArrayList<>();
        for (String assignment : flip) {
            combined.add("SET " + assignment);
        }
        combined.add(queryString);
        ComparatorHelper.assumeResultSetsAreEqual(defaultResult, flippedResult, queryString, combined, state);
    }

    static List<String[]> flipsForQuery(List<String[]> flips, String query, List<YSQLTable> bucketTables) {
        boolean readsHashCode = query.contains("yb_hash_code(") || bucketTables.stream()
                .anyMatch(t -> Pattern.compile("\\b" + Pattern.quote(t.getName()) + "\\b").matcher(query).find());
        if (!YugabyteBugs.bugSkipBindingScanKeysIgnoresHashCode || !readsHashCode) {
            return flips;
        }
        return flips.stream().filter(f -> !SKIP_BINDING_SCAN_KEYS.equals(f[0])).collect(Collectors.toList());
    }

    // Shapes the PostgreSQL 17/18 flips act on, which random WHERE-only queries never contain: a self-join on a unique
    // key (self-join elimination), GROUP BY over reordered columns with ordered aggregates (group-by reordering,
    // presorted aggregates) and DISTINCT over reordered columns (distinct reordering).
    private String pgShapedQuery(List<YSQLTable> tables) {
        if (Randomly.getBoolean()) {
            String[] key = YSQLCatalogNames.random(state, UNIQUE_KEYS).split("\\u0001", 2);
            return "SELECT a.*, b." + key[1] + " FROM " + key[0] + " a JOIN " + key[0] + " b ON a." + key[1] + " = b."
                    + key[1];
        }
        YSQLTable table = Randomly.fromList(tables);
        List<YSQLColumn> exact = table.getColumns().stream().filter(c -> EXACT_TYPES.contains(c.getType()))
                .collect(Collectors.toList());
        if (exact.isEmpty()) {
            throw new IgnoreMeException();
        }
        List<YSQLColumn> group = Randomly.nonEmptySubset(exact);
        List<YSQLColumn> reversed = new ArrayList<>(group);
        Collections.reverse(reversed);
        String groupList = group.stream().map(YSQLColumn::getName).collect(Collectors.joining(", "));
        String reversedList = reversed.stream().map(YSQLColumn::getName).collect(Collectors.joining(", "));
        if (Randomly.getBoolean()) {
            return "SELECT DISTINCT " + reversedList + " FROM " + table.getName() + " ORDER BY " + groupList;
        }
        String a = Randomly.fromList(exact).getName();
        return "SELECT " + groupList + ", count(*), count(" + a + "), min(" + a + "), max(" + a + "), array_agg(" + a
                + " ORDER BY " + a + ") FROM " + table.getName() + " GROUP BY " + reversedList + " ORDER BY "
                + groupList;
    }

    // SELECT DISTINCT over a join whose other side filters on an equality of two of its own columns. The planner makes
    // that equality an equivalence class and may serve it with a distinct index scan whose pathkeys the Unique above it
    // cannot find (YB #36402, #36013).
    private String distinctJoinQuery(List<YSQLTable> tables) {
        YSQLTable inner = Randomly.fromList(tables);
        List<List<YSQLColumn>> pairs = inner.getColumns().stream().filter(c -> EXACT_TYPES.contains(c.getType()))
                .collect(Collectors
                        .groupingBy(c -> INTEGER_TYPES.contains(c.getType()) ? YSQLDataType.INT : c.getType()))
                .values().stream().filter(group -> group.size() > 1).collect(Collectors.toList());
        if (pairs.isEmpty()) {
            throw new IgnoreMeException();
        }
        List<YSQLColumn> pair = Randomly.extractNrRandomColumns(Randomly.fromList(pairs), 2);
        String equality = "r." + pair.get(0).getName() + " = r." + pair.get(1).getName();
        YSQLTable outer = Randomly.fromList(tables);
        List<YSQLColumn> outerColumns = outer.getColumns().stream().filter(c -> EXACT_TYPES.contains(c.getType()))
                .collect(Collectors.toList());
        if (outerColumns.isEmpty()) {
            throw new IgnoreMeException();
        }
        String select = "SELECT DISTINCT l." + Randomly.fromList(outerColumns).getName()
                + (Randomly.getBooleanWithRatherLowProbability() ? ", r." + pair.get(0).getName() : "");
        if (Randomly.getBoolean()) {
            return select + " FROM " + outer.getName() + " l JOIN " + inner.getName() + " r ON " + equality;
        }
        return select + " FROM " + outer.getName() + " l, " + inner.getName() + " r WHERE " + equality;
    }

    // DISTINCT over the hash and a range column of an index with an IN list on the hash column (YB #41701), plain or as
    // the inner side of a join on the hash column.
    private String hashInListQuery() {
        String[] key = YSQLCatalogNames.random(state, HASH_RANGE_KEYS).split("\\u0001", 3);
        String table = key[0];
        String h = key[1];
        String r = key[2];
        String existing = YSQLCatalogNames.random(state, "SELECT coalesce(string_agg(v::text, ', '), '0') FROM"
                + " (SELECT DISTINCT " + h + " AS v FROM " + table + " WHERE " + h + " IS NOT NULL LIMIT 5) s");
        String list = existing + ", " + Randomly.getNotCachedInteger(-5, 10);
        String distinct = Randomly.getBoolean() ? "DISTINCT " : "";
        if (Randomly.getBooleanWithRatherLowProbability()) {
            return "SELECT " + distinct + "t." + h + ", t." + r + " FROM (VALUES (" + list.replace(", ", "), (")
                    + ")) v(k) JOIN " + table + " t ON t." + h + " = v.k";
        }
        return "SELECT " + distinct + h + ", " + r + " FROM " + table + " WHERE " + h + " IN (" + list + ")";
    }

    private void checkMergeScanCollationOrder(YSQLTable table) throws SQLException {
        SQLQueryAdapter seed = YSQLMergeScanQueryGenerator.generateCollationSeed(table);
        state.getState().getLocalState().log(seed.getQueryString());
        seed.execute(state);
        long first = Randomly.getNotCachedInteger(0, 2);
        String merged = YSQLMergeScanQueryGenerator.generateCollationOrder(table, first, first + 1, true);
        String sorted = YSQLMergeScanQueryGenerator.generateCollationOrder(table, first, first + 1, false);
        capturePlan(merged, "merge scan");
        List<String> mergedResult = ComparatorHelper.getResultSetAllColumnsAsString(merged, errors, state);
        List<String> sortedResult = ComparatorHelper.getResultSetAllColumnsAsString(sorted, errors, state);
        assertSameOrder(mergedResult, sortedResult, merged, sorted);
    }

    public static void assertSameOrder(List<String> mergedResult, List<String> sortedResult, String merged,
            String sorted) {
        if (!mergedResult.equals(sortedResult)) {
            throw new AssertionError(
                    "Merge scan returns rows in a different order than a sort: " + mergedResult + " and " + sortedResult
                            + System.lineSeparator() + merged + ";" + System.lineSeparator() + sorted + ";");
        }
    }

    // Aggregates over a plain scan are pushed down to DocDB (Partial Aggregate); over an OFFSET 0 subquery they run in
    // the query layer. Both must return the same values, including how they print (YB #36389, #36151).
    private void checkAggregatePushdown() throws SQLException {
        YSQLTable table = state.getSchema().getRandomTableOrBailout(t -> !t.isView());
        List<YSQLColumn> exact = table.getColumns().stream().filter(c -> EXACT_TYPES.contains(c.getType()))
                .filter(c -> !(YugabyteBugs.bugPushedMinMaxCharDropsPadding && c.getType() == YSQLDataType.CHAR))
                .collect(Collectors.toList());
        if (exact.isEmpty()) {
            throw new IgnoreMeException();
        }
        YSQLColumn column = Randomly.fromList(exact);
        String c = column.getFullQualifiedName();
        String aggregates = "count(*), count(" + c + "), min(" + c + "), max(" + c + ")"
                + (INTEGER_TYPES.contains(column.getType()) ? ", sum(" + c + ")" : "");
        String where = "";
        if (Randomly.getBoolean()) {
            YSQLExpressionGenerator gen = new YSQLExpressionGenerator(state).setColumns(table.getColumns());
            where = " WHERE " + YSQLVisitor.asString(gen.generateExpression(0, YSQLDataType.BOOLEAN));
        }
        String pushed = "SELECT " + aggregates + " FROM " + table.getName() + where;
        // The subquery takes the table's name as its alias, so the qualified column names resolve in both queries.
        String local = "SELECT " + aggregates + " FROM (SELECT * FROM " + table.getName() + where + " OFFSET 0) "
                + table.getName();
        capturePlan(pushed, "pushed down");
        List<String> pushedResult = ComparatorHelper.getResultSetAllColumnsAsString(pushed, errors, state);
        List<String> localResult = ComparatorHelper.getResultSetAllColumnsAsString(local, errors, state);
        ComparatorHelper.assumeResultSetsAreEqual(pushedResult, localResult, pushed, List.of(local), state);
    }

    // AMP: the flipped run then reads its pages from the page server instead of shared buffers. Plain PostgreSQL
    // has no clear_buffer_cache(); after the first refusal this oracle stops asking.
    private void dropBufferCache() throws SQLException {
        if (state.isPgCompatible() && bufferCacheCanBeDropped) {
            bufferCacheCanBeDropped = YSQLStorageProbeGenerator.clearBufferCache().execute(state);
        }
    }

    private void capturePlan(String query, String configuration) throws SQLException {
        String explain = "EXPLAIN (VERBOSE, COSTS OFF) " + query;
        state.getState().getLocalState().log(explain);
        List<String> plan = ComparatorHelper.getResultSetFirstColumnAsString(explain, errors, state);
        state.getState().getLocalState()
                .log("-- " + configuration + "\n-- " + String.join("\n", plan).replace("\n", "\n-- "));
    }

    private void applyGuc(String[] flip, boolean set) throws SQLException {
        for (String assignment : flip) {
            String stmt;
            if (set) {
                stmt = "SET " + assignment;
            } else {
                String param = assignment.substring(0, assignment.indexOf('='));
                stmt = "RESET " + param;
            }
            boolean success = new SQLQueryAdapter(stmt, gucErrors).execute(state);
            if (set && !success) {
                // GUC unavailable on this build/version - the comparison would be meaningless, skip this round.
                throw new IgnoreMeException();
            }
        }
    }

    // ypw.f_bulk inserts with one INSERT ... SELECT and counts with PERFORM; ypw.f_loop inserts row by row and counts
    // with SELECT count(*) INTO. Both insert keys lo+1..lo+n and return the number of rows with k > OWN_WRITES_ROWS.
    static String functionBody(boolean loop) {
        String insert = loop ? "FOR i IN 1..n LOOP INSERT INTO ypw.t VALUES (lo + i, i); END LOOP;"
                : "INSERT INTO ypw.t SELECT lo + s, s FROM generate_series(1, n) s;";
        String count = loop ? "SELECT count(*) INTO cnt FROM ypw.t WHERE k > " + OWN_WRITES_ROWS + ";"
                : "PERFORM * FROM ypw.t WHERE k > " + OWN_WRITES_ROWS + "; GET DIAGNOSTICS cnt = ROW_COUNT;";
        return "CREATE OR REPLACE FUNCTION ypw." + (loop ? "f_loop" : "f_bulk")
                + "(lo int, n int) RETURNS bigint AS $$ DECLARE cnt bigint; BEGIN " + insert + " " + count
                + " RETURN cnt; END; $$ LANGUAGE plpgsql";
    }

    // In one transaction, plpgsql functions insert rows and then scan the table with a forced parallel plan. Each scan
    // must see every row inserted so far, including rows the leader still buffers (#33196). Always rolls back.
    private void checkParallelOwnWrites() throws SQLException {
        if (YugabyteBugs.bugParallelWorkerMissesBufferedWrites) {
            throw new IgnoreMeException();
        }
        boolean pg = state.isPgCompatible();
        ensureOwnWritesScratch();
        List<String> log = new ArrayList<>();
        try (Connection a = openSession()) {
            execute(a, "SET statement_timeout = " + OWN_WRITES_TIMEOUT_MS, log);
            if (!pg) {
                setIfSupported(a, "yb_test_force_parallel", Randomly.fromOptions("force", "force", "prefer"), log);
                setIfSupported(a, "yb_speculatively_execute_pl_statements", Randomly.fromOptions("on", "on", "off"),
                        log);
                setIfSupported(a, "yb_whitelist_extra_statements_for_pl_speculative_execution",
                        Randomly.fromOptions("on", "on", "off"), log);
            }
            execute(a, "SET parallel_setup_cost = 0", log);
            execute(a, "SET parallel_tuple_cost = 0", log);
            execute(a, "SET min_parallel_table_scan_size = 0", log);
            execute(a, "SET max_parallel_workers_per_gather = " + Randomly.fromOptions(1, 2, 4), log);
            execute(a, "SET parallel_leader_participation = " + Randomly.fromOptions("off", "off", "on"), log);
            String isolation = Randomly.fromOptions("REPEATABLE READ", "REPEATABLE READ", "READ COMMITTED",
                    "SERIALIZABLE");
            execute(a, "BEGIN ISOLATION LEVEL " + isolation, log);
            // Plan the scan once first: a cached parallel plan is what the upstream reproducer needs.
            runOwnWrites(a, "EXPLAIN (ANALYZE, COSTS OFF, TIMING OFF, SUMMARY OFF) SELECT * FROM ypw.t WHERE k > "
                    + OWN_WRITES_ROWS, log);
            int calls = 1 + (int) Randomly.getNotCachedInteger(0, 3);
            int inserted = 0;
            for (int i = 0; i < calls; i++) {
                int n = 1 + (int) Randomly.getNotCachedInteger(0, 40);
                String fn = Randomly.getBoolean() ? "ypw.f_bulk" : "ypw.f_loop";
                long got = Long.parseLong(
                        runOwnWrites(a, "SELECT " + fn + "(" + (OWN_WRITES_ROWS + inserted) + ", " + n + ")", log));
                inserted += n;
                if (got != inserted) {
                    throw new AssertionError("parallel scan inside " + fn + " under " + isolation + " saw " + got
                            + " of the transaction's " + inserted + " inserted rows\n" + String.join("\n", log));
                }
            }
            long total = Long
                    .parseLong(runOwnWrites(a, "SELECT count(*) FROM ypw.t WHERE k > " + OWN_WRITES_ROWS, log));
            if (total != inserted) {
                throw new AssertionError("parallel count under " + isolation + " saw " + total
                        + " of the transaction's " + inserted + " inserted rows\n" + String.join("\n", log));
            }
            execute(a, "ROLLBACK", log);
        }
    }

    // A GUC the server does not have (older build) or does not let us set is skipped, not reported.
    private static void setIfSupported(Connection con, String name, String value, List<String> log) {
        try {
            execute(con, "SET " + name + " = " + value, log);
        } catch (SQLException e) {
            log.remove(log.size() - 1);
        }
    }

    private static String runOwnWrites(Connection con, String sql, List<String> log) {
        try {
            return queryLast(con, sql, log);
        } catch (SQLException e) {
            String msg = String.valueOf(e.getMessage());
            if (msg.contains("canceling statement due to statement timeout")) {
                throw new AssertionError("statement did not finish in " + OWN_WRITES_TIMEOUT_MS + " ms (hang?)\n"
                        + String.join("\n", log), e);
            }
            ExpectedErrors transactionErrors = new ExpectedErrors();
            YSQLErrors.addTransactionErrors(transactionErrors);
            if (transactionErrors.errorIsExpected(msg)) {
                throw new IgnoreMeException();
            }
            throw new AssertionError("statement failed: " + msg + "\n" + String.join("\n", log), e);
        }
    }

    // A 1000-row table and the two functions only the own-writes check uses.
    private void ensureOwnWritesScratch() {
        try (Statement s = state.getConnection().createStatement()) {
            try (ResultSet rs = s.executeQuery("SELECT (SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid ="
                    + " c.relnamespace WHERE n.nspname = 'ypw' AND c.relname = 't') + (SELECT count(*) FROM pg_proc p"
                    + " JOIN pg_namespace n ON n.oid = p.pronamespace WHERE n.nspname = 'ypw'"
                    + " AND p.proname IN ('f_bulk', 'f_loop'))")) {
                if (rs.next() && rs.getInt(1) == 3) {
                    return;
                }
            }
            s.execute("CREATE SCHEMA IF NOT EXISTS ypw");
            s.execute("CREATE TABLE IF NOT EXISTS ypw.t (k int PRIMARY KEY, v int)");
            s.execute("INSERT INTO ypw.t SELECT g, g FROM generate_series(1, " + OWN_WRITES_ROWS
                    + ") g ON CONFLICT DO NOTHING");
            s.execute("ANALYZE ypw.t");
            s.execute(functionBody(false));
            s.execute(functionBody(true));
        } catch (SQLException e) {
            throw new IgnoreMeException(); // a concurrent DDL or a missing feature; try again next check
        }
    }

    private Connection openSession() throws SQLException {
        try (Statement s = state.getConnection().createStatement()) {
            String url = s.getConnection().getMetaData().getURL();
            return DriverManager.getConnection(url, state.getOptions().getUserName(), state.getOptions().getPassword());
        }
    }

    private static void execute(Connection con, String sql, List<String> log) throws SQLException {
        log.add("-- " + sql + ";");
        try (Statement s = con.createStatement()) {
            s.execute(sql);
        }
    }

    // The first column of the last row (EXPLAIN returns several rows; only its side effect matters).
    private static String queryLast(Connection con, String sql, List<String> log) throws SQLException {
        log.add("-- " + sql + ";");
        String last = null;
        try (Statement s = con.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                last = rs.getString(1);
            }
        }
        return last;
    }
}
