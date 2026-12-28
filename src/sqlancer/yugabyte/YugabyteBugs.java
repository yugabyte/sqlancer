package sqlancer.yugabyte;

public final class YugabyteBugs {

    // https://github.com/yugabyte/yugabyte-db/issues/14330
    public static boolean bug14330 = true;

    // https://github.com/yugabyte/yugabyte-db/issues/6800: a logical AND/OR whose operands are values (not
    // conditions) aborts the tserver via a CHECK in ql_expr.cc (EvalQLCondition) when evaluated in a value context
    // such as a SELECT projection list or ORDER BY, or in a partial index predicate on a write to the table.
    // While unfixed, do not generate logical operators there so the fuzzer can explore past this crash.
    public static boolean bugYcqlLogicalInValueContext = true;

    // https://github.com/yugabyte/yugabyte-db/issues/8702: YCQL accepts a partial index predicate that names no
    // column (WHERE true), then every write to the table fails with "illegal or unknown operator".
    public static boolean bug8702 = true;

    // YSQL: the optimizer estimates the selectivity of arbitrary boolean expressions coarsely and non-monotonically
    // (e.g. "A OR B" can be estimated below "A"), so the CERT oracle's predicate-selectivity mutations (WHERE/AND/OR)
    // produce false positives rather than real cardinality bugs. While this holds, YSQLCERTOracle keeps only the
    // structural mutations (DISTINCT/GROUP BY/HAVING/LIMIT); flip to false to restore predicate coverage once YB's
    // estimator is monotone.
    public static boolean cardinalityEstimatePredicateSelectivityUnstable = true;

    // YSQL: the planner raises the internal error "variable not found in subplan target list" for some correlated
    // subqueries over inheritance parents (e.g. DELETE FROM ONLY t WHERE NOT EXISTS (SELECT ... FROM p*, ONLY t, ...)).
    // Known YB bug; tolerate the error while unfixed and flip to false to start catching it once resolved.
    public static boolean bugPlannerVariableNotFoundInSubplan = true;

    // YSQL: EXTRACT(field FROM ts AT TIME ZONE '<named zone>') raises "time zone \"...\" not recognized" when
    // yb_enable_expression_pushdown=on because the DocDB tserver's postgres backend cannot locate share/timezone
    // (reproduces on production release tarballs; offset zones like '+00' are unaffected). Phorge D51850 /
    // yugabyte-db#30815 (closed); no longer reproduces on master, so the error is reported again.
    public static boolean bugTimezoneNotRecognizedUnderPushdown;

    // YSQL: yb_hash_code() allocated its key buffer with alloca(size) where size is the encoded size of its arguments,
    // so an argument larger than the ~8 MB backend stack (e.g. yb_hash_code(repeat('x', 10000000))) crashed the backend
    // with SIGSEGV. Fixed on master by yugabyte-db a0310161797 (palloc); set to true against older builds to give
    // yb_hash_code only leaf arguments (constants or columns). https://github.com/yugabyte/yugabyte-db/issues/34210
    public static boolean bugYbHashCodeUnboundedAlloca;

    // YSQL: a batched nested loop pushes "yb_hash_code(k) = ANY(ARRAY[...])" into the inner index scan, and the
    // executor rejects it with "indexqual doesn't have key on left side" (e.g. t1 LEFT JOIN t4 ON
    // yb_hash_code(t4.c0) = t1.c4). Tolerate the error while unfixed.
    // https://github.com/yugabyte/yugabyte-db/issues/34212
    public static boolean bugYbHashCodeSaopIndexQual = true;

    // YSQL: while a REPEATABLE READ transaction holds a row lock, a READ COMMITTED "SELECT ... FOR <strength> NOWAIT"
    // on a conflicting strength does not fail with "could not obtain lock on row". It aborts the holder ("expired or
    // aborted by a conflict") and returns the locked rows. Two READ COMMITTED sessions behave correctly. While this
    // holds, YSQLSkipLockedOracle checks NOWAIT only when both sessions are READ COMMITTED and
    // yb_enable_read_committed_isolation is on.
    public static boolean bugNowaitAbortsRepeatableReadHolder = true;

    // YSQL: "UPDATE t SET pk = pk" (a primary-key column set to its own value) takes no row lock. Another session's
    // FOR SHARE SKIP LOCKED returns the row, FOR SHARE NOWAIT does not fail, and a concurrent UPDATE of the row does
    // not
    // wait. A same-value update of a non-key column locks correctly; yb_skip_redundant_update_ops and
    // yb_update_optimization_infra do not change it. While this holds, YSQLSkipLockedOracle does not lock rows through
    // same-value updates of primary-key columns.
    public static boolean bugSameValuePrimaryKeyUpdateTakesNoLock = true;

    // YSQL: under SERIALIZABLE, "FOR <strength> SKIP LOCKED" and "NOWAIT" only raise a WARNING ("not supported yet for
    // SERIALIZABLE isolation") and then wait like a plain lock. While this holds, YSQLSkipLockedOracle does not run the
    // SKIP LOCKED / NOWAIT reader under SERIALIZABLE in YugabyteDB mode.
    // https://github.com/yugabyte/yugabyte-db/issues/11761
    public static boolean bugSkipLockedUnsupportedInSerializable = true;

    // YSQL: a row lock wait does not honor lock_timeout; "SET lock_timeout = '500ms'" then a conflicting
    // "SELECT ... FOR UPDATE" waits for the holder instead of failing with "canceling statement due to lock timeout",
    // at every isolation level. While this holds, YSQLSkipLockedOracle does not run its lock_timeout reader in
    // YugabyteDB mode.
    // https://github.com/yugabyte/yugabyte-db/issues/29549
    public static boolean bugRowLockIgnoresLockTimeout = true;

    // YSQL: a SERIALIZABLE transaction's reads lock coarsely (not just the rows read). After "SELECT ... WHERE k IN
    // (1, 2)" in a SERIALIZABLE transaction, another session's "FOR UPDATE SKIP LOCKED" skips every row of the table.
    // While this holds, YSQLSkipLockedOracle does not use SERIALIZABLE for the lock holder in YugabyteDB mode.
    // https://github.com/yugabyte/yugabyte-db/issues/9517
    public static boolean bugSerializableReadsLockCoarsely = true;

    // YSQL: on a partitioned table, "SELECT ... FOR UPDATE NOWAIT" on a row another transaction holds fails with
    // "could not serialize access ... (yb_max_query_layer_retries ... exhausted)" (40001) instead of "could not obtain
    // lock on row" (55P03) when that row is not in the last partition scanned. While this holds,
    // YSQLSkipLockedOracle does not use NOWAIT on a table with partitions or children in YugabyteDB mode.
    // https://github.com/yugabyte/yugabyte-db/issues/34844
    public static boolean bugNowaitOnPartitionedTableRetriesAsConflict = true;

    // YSQL: on a table with 2+ tablets, a row that "SELECT ... FOR NO KEY UPDATE SKIP LOCKED" skipped (another
    // transaction holds it FOR SHARE) stays invisible to a third session's "FOR SHARE SKIP LOCKED" until the skipping
    // transaction ends: the skipped request stays registered as a granted row lock. One tablet is correct.
    // While this holds, YSQLSkipLockedOracle lets its second consumer also skip the rows the first consumer skipped.
    // https://github.com/yugabyte/yugabyte-db/issues/34752
    public static boolean bugSkippedRowStaysLockedOnMultiTabletTable = true;

    // YSQL: with SKIP LOCKED read-ahead, "FOR UPDATE OF t1 SKIP LOCKED FOR KEY SHARE OF t2 SKIP LOCKED" over a join
    // kept a lock on the t2 partner of a skipped t1 row. Fixed on master by yugabyte-db f00f578610; set to true against
    // older builds to leave out the join-partner read of YSQLSkipLockedOracle.
    // https://github.com/yugabyte/yugabyte-db/issues/39691
    public static boolean bugSkipLockedLocksJoinPartnerOfSkippedRow;

    // YSQL debug builds: "ALTER TABLE ONLY t DROP CONSTRAINT c" fails Assert(cmd->subtype != AT_DropConstraint) in
    // yb_cmds.c and crashes the backend. While this holds, ALTER TABLE does not combine ONLY with DROP CONSTRAINT on
    // servers with debug_assertions = on.
    // https://github.com/yugabyte/yugabyte-db/issues/26227
    public static boolean bugAlterTableOnlyDropConstraintAssert = true;

    // YSQL: yb_index_check() is marked PARALLEL SAFE, but in a parallel worker (for example with
    // force_parallel_mode = on, which the generators can set) it fails with "cannot update SecondarySnapshot during a
    // parallel operation". While this holds, YSQLIndexCheckGenerator expects that error.
    public static boolean bugIndexCheckFailsInParallelWorker = true;

    // YSQL: "BEGIN READ ONLY; ANALYZE t; COMMIT;" failed at COMMIT with "cannot execute DELETE in a read-only
    // transaction" because the catalog version increment ran through the executor. Fixed on master by yugabyte-db
    // 948a523f32a; set to true against older builds to tolerate the error.
    // https://github.com/yugabyte/yugabyte-db/issues/34575
    public static boolean bugAnalyzeInReadOnlyTransactionFails;

    // YSQL: a parallel worker did not see rows the leader still buffered under yb_speculatively_execute_pl_statements,
    // so a scan in a plpgsql function missed the function's own inserts. Fixed on master by yugabyte-db 2e7a0e26528;
    // set to true against older builds to skip the parallel own-writes check of YSQLScanGUCOracle.
    // https://github.com/yugabyte/yugabyte-db/issues/33196
    public static boolean bugParallelWorkerMissesBufferedWrites;

    // YSQL: ROLLBACK TO SAVEPOINT released table locks taken before the savepoint, so a concurrent ALTER TABLE ADD
    // CONSTRAINT no longer waited. Fixed on master by yugabyte-db 013f0e921e5; set to true against older builds to run
    // the table-lock check of YSQLSkipLockedOracle without savepoints.
    // https://github.com/yugabyte/yugabyte-db/issues/34734
    public static boolean bugRollbackToSavepointReleasesTableLocks;

    // YSQL: MIN/MAX over a CHAR(n) column pushed down to DocDB return the value without its trailing blank padding,
    // while the same aggregate in the query layer returns it padded. While this holds, the aggregate pushdown check of
    // YSQLScanGUCOracle skips CHAR columns.
    // https://github.com/yugabyte/yugabyte-db/issues/36389
    public static boolean bugPushedMinMaxCharDropsPadding = true;

    // YSQL: SELECT DISTINCT over a join fails with "could not find pathkey item to sort" when the other table filters
    // on an equality of two of its own columns that an index covers and distinct pushdown is on; a single-table
    // DISTINCT with "c IN (<expression over its own columns>)" fails the same way. While this holds, every query
    // expects that error (YSQLErrors.addKnownIssues).
    // https://github.com/yugabyte/yugabyte-db/issues/36402
    public static boolean bugDistinctJoinPathkeyNotFound = true;

    // YSQL: DISTINCT on hash and range index columns with a hash-column IN list fails with "Wrong number of columns in
    // scan target" on builds from yugabyte-db 6bd64a90890 up to the fix 21381243079.
    // https://github.com/yugabyte/yugabyte-db/issues/41701
    public static boolean bugDistinctHashColumnListScanTarget;

    // YSQL: a comparison on an ICU-collated text column with an explicit C-like collation (e.g. v > 'M' COLLATE "C")
    // is pushed to DocDB as a Storage Filter of an index scan and drops matching rows. While this holds, the
    // expression generator writes explicit COLLATE clauses only with ICU collations.
    // https://github.com/yugabyte/yugabyte-db/issues/36631
    public static boolean bugPushedFilterIgnoresExplicitCollation = true;

    // YSQL: with yb_enable_primary_key_decode_from_index = on, an Index Only Scan on a secondary index returns the
    // stored key bytes of a collated text range primary key and drops the padding of a char(n) primary key. While this
    // holds, YSQLScanGUCOracle and YSQLDQPOracle do not turn that setting on.
    // https://github.com/yugabyte/yugabyte-db/issues/36506
    public static boolean bugPrimaryKeyDecodeFromIndexReturnsKeyBytes = true;

    // YSQL: an index condition on a key column (e.g. k >= 0, or h = 1 on a hash key) let the index scan bind a
    // non-equality "k > ANY (ARRAY[...])" on the same column as a scalar range bound, returning wrong rows or crashing
    // the backend. Fixed on master by yugabyte-db a3581e32081; set to true against older builds to stop generating
    // array ANY/ALL comparisons. https://github.com/yugabyte/yugabyte-db/issues/35030
    public static boolean bugArrayQuantifiedComparisonBoundAsScalar;

    // YSQL: ALTER TABLE ADD COLUMN ... DEFAULT f(), with f a VOLATILE SQL function that planning inlines to a constant,
    // left the existing rows NULL. Fixed on master by yugabyte-db 359e090b3c6; set to true against older builds to
    // expect the error YSQLAddColumnDefaultGenerator raises. https://github.com/yugabyte/yugabyte-db/issues/37663
    public static boolean bugAddColumnInlinedSqlDefaultReadsNull;

    // YSQL: age(timestamptz, timestamptz) is IMMUTABLE but reads the session TimeZone, so a filter using it was pushed
    // to DocDB, which has no session TimeZone, and the tserver crashed with SIGSEGV. Fixed on master by yugabyte-db
    // fd5bdcfd104; set to true against older builds to generate only age(timestamp, timestamp).
    // https://github.com/yugabyte/yugabyte-db/issues/35973
    public static boolean bugAgeTimestamptzPushdownCrash;

    // YSQL: an ANY/ALL over an empty array is treated as strict below the top of WHERE, so the planner reduces an
    // outer join to an inner join and drops the NULL-extended rows (#37820); pushed down to DocDB, it can also
    // evaluate to NULL (#36895). While this holds, the expression generator writes no empty arrays.
    // https://github.com/yugabyte/yugabyte-db/issues/37820
    public static boolean bugEmptyArrayComparisonReducesOuterJoin = true;

    // YSQL: with yb_test_skip_binding_scan_keys = on, a yb_hash_code(c) range condition is not rechecked and returns
    // rows outside the range, and a merge scan over a yb_hash_code bucket key can return no rows. While this holds,
    // YSQLScanGUCOracle does not set it for queries over yb_hash_code or a hash-bucket table.
    public static boolean bugSkipBindingScanKeysIgnoresHashCode = true;

    // YSQL: a merge scan over an index holding one column in two collations sorted the merged streams on the wrong
    // one, returning rows out of order or crashing the backend. Fixed on master by yugabyte-db 69c9c2d4ccf; set to
    // true against older builds to skip the collation order check of YSQLScanGUCOracle.
    // https://github.com/yugabyte/yugabyte-db/issues/38181
    public static boolean bugMergeScanSortsOnWrongCollationColumn;

    private YugabyteBugs() {
    }

}
