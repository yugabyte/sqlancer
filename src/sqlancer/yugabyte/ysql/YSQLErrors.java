package sqlancer.yugabyte.ysql;

import sqlancer.common.query.ExpectedErrors;
import sqlancer.yugabyte.YugabyteBugs;

public final class YSQLErrors {

    private YSQLErrors() {
    }

    public static void addKnownIssues(ExpectedErrors errors) {
        errors.add("Read time should NOT be specified for serializable isolation level");
        // A serializable transaction that switches to read only mid-way (e.g. a nested BEGIN READ ONLY).
        errors.add("Attempt to change effective isolation");
        errors.add("Table with identifier");
        errors.add("Restarting a DDL transaction not supported");
        errors.add("An I/O error occurred while sending to the backend");
        errors.add("RPC");
        errors.add("lost connection to parallel worker");
        errors.add("This connection has been closed.");
        errors.add("terminating connection due to administrator command");
        errors.add("is not a partition of relation");
        errors.add("marked for deletion");
        errors.add("hit the limit");
        errors.add("insufficient disk space");
        // Cluster-wide tablet replica cap; any DDL that creates tablets (CREATE TABLE/INDEX/MV, TRUNCATE, REFRESH)
        // can hit it once a long run has accumulated tables.
        errors.add("exceed the safe system maximum");
        errors.add("NullTest indexqual has wrong key");
        if (YugabyteBugs.bugYbHashCodeSaopIndexQual) {
            errors.add("indexqual doesn't have key on left side");
        }
        if (YugabyteBugs.bugDistinctJoinPathkeyNotFound) {
            errors.add("could not find pathkey item to sort");
        }
        if (YugabyteBugs.bugDistinctHashColumnListScanTarget) {
            errors.add("Wrong number of columns in scan target");
        }
        if (YugabyteBugs.bugPlannerVariableNotFoundInSubplan) {
            errors.add("variable not found in subplan target list");
        }
        if (YugabyteBugs.bugTimezoneNotRecognizedUnderPushdown) {
            // "time zone \"UTC\" not recognized" (or similar zone name) - regex avoids masking unrelated
            // "not recognized" errors that don't involve a quoted zone name.
            errors.addRegexString("time zone \"[^\"]+\" not recognized");
        }
    }

    public static void addCommonFetchErrors(ExpectedErrors errors) {
        addKnownIssues(errors);
        addRowLockingErrors(errors);

        errors.add("must be called before any query");
        errors.add("cannot be applied when");
        errors.add("cannot be referenced from this part of the query");
        errors.add("cannot be used as replica identity");

        errors.add("FULL JOIN is only supported with merge-joinable or hash-joinable join conditions");
        errors.add("missing FROM-clause entry for table");
        errors.add("set-returning functions are not allowed in JOIN conditions");
        errors.add("set-returning functions are not allowed in WHERE");
        errors.add("set-returning functions are not allowed in partition key expressions");
        errors.add("set-returning functions are not allowed in VALUES");
        errors.add("set-returning functions are not allowed in RETURNING");
        errors.add("set-returning functions are not allowed in HAVING");
        errors.add("argument of IN must not return a set");
        errors.add("argument of NOT must not return a set");
        errors.add("argument of AND must not return a set");
        errors.add("argument of OR must not return a set");
        errors.add("set-returning functions are not allowed in CASE");
        errors.add("set-returning functions are not allowed in expressions");

        errors.add("canceling statement due to statement timeout");
        errors.add("LATERAL reference to table");
        // Large metamorphic queries (cross joins, LATERAL) can spill past temp_file_limit - a resource cap, not a bug.
        errors.add("temporary file size exceeds temp_file_limit");
    }

    public static void addCommonTableErrors(ExpectedErrors errors) {
        errors.add("specified value cannot be cast to type real for column");
        errors.add("PRIMARY KEY containing column of type 'INET' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'VARBIT' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'INT4RANGE' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'INT8RANGE' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'NUMRANGE' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'TSRANGE' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'TSTZRANGE' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'DATERANGE' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'JSON' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'JSONB' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'CIDR' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'MACADDR' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'POINT' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'LINE' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'LSEG' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'BOX' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'PATH' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'POLYGON' not yet supported");
        errors.add("PRIMARY KEY containing column of type 'CIRCLE' not yet supported");
        errors.add("INDEX on column of type 'INET' not yet supported");
        errors.add("INDEX on column of type 'VARBIT' not yet supported");
        errors.add("INDEX on column of type 'INT4RANGE' not yet supported");
        errors.add("INDEX on column of type 'INT8RANGE' not yet supported");
        errors.add("INDEX on column of type 'NUMRANGE' not yet supported");
        errors.add("INDEX on column of type 'TSRANGE' not yet supported");
        errors.add("INDEX on column of type 'TSTZRANGE' not yet supported");
        errors.add("INDEX on column of type 'DATERANGE' not yet supported");
        errors.add("INDEX on column of type 'JSON' not yet supported");
        errors.add("INDEX on column of type 'JSONB' not yet supported");
        errors.add("INDEX on column of type 'CIDR' not yet supported");
        errors.add("INDEX on column of type 'MACADDR' not yet supported");
        errors.add("INDEX on column of type 'POINT' not yet supported");
        errors.add("INDEX on column of type 'LINE' not yet supported");
        errors.add("INDEX on column of type 'LSEG' not yet supported");
        errors.add("INDEX on column of type 'BOX' not yet supported");
        errors.add("INDEX on column of type 'PATH' not yet supported");
        errors.add("INDEX on column of type 'POLYGON' not yet supported");
        errors.add("INDEX on column of type 'CIRCLE' not yet supported");
        errors.add("INDEX on column of type 'INTERVAL' not yet supported");
        errors.add("INDEX on column of type 'BOOLARRAY' not yet supported");
        errors.add("INDEX on column of type 'INT4ARRAY' not yet supported");
        errors.add("INDEX on column of type 'TEXTARRAY' not yet supported");
        errors.add("cannot be changed");
        errors.add("cannot split table that does not have primary key");
        errors.add("exceed the safe system maximum");
        errors.add("partitioned tables cannot be unlogged"); // PostgreSQL 18; YugabyteDB ignores UNLOGGED
        // PostgreSQL 18 temporal keys: non-range column types, missing PERIOD in a referencing foreign key.
        errors.add("WITHOUT OVERLAPS");
        errors.add("cannot use subquery in check constraint");
        errors.add("cannot use subquery in DEFAULT expression");
        errors.add("cannot use subquery in partition key expression");
        errors.add("cannot use subquery in column generation expression");
    }

    public static void addTransactionErrors(ExpectedErrors errors) {
        addKnownIssues(errors);

        errors.add("Restart read required");
        errors.add("could not serialize access due to concurrent update");
        errors.add("Timed out waiting");
        errors.add("in a read-only transaction");
        errors.add("Conflicts with committed transaction");
        errors.add("cannot insert a non-DEFAULT value into column");
        errors.add("Operation failed. Try again");
        errors.add("Value write after transaction start");
        errors.add("no partition of relation");
        // YugabyteDB Read-Committed specific errors
        errors.add("Read Committed isolation level not supported");
        errors.add("yb_enable_read_committed_isolation must be enabled");
        errors.add("could not serialize access due to read/write dependencies among transactions");
        // Serializable isolation picks its read time in the storage layer, so statements that supply a read time
        // (e.g. ANALYZE run inside a serializable transaction) are rejected - legitimate YB behavior, not a bug.
        errors.add("Serializable transaction picks the read time in the storage layer");
        errors.add("Transaction aborted");
        errors.add("Transaction conflicted");
        errors.add("current transaction is aborted, commands ignored until end of transaction block");
        errors.add("current transaction is expired or aborted");
        errors.add("all acquired object locks have been released");
        // TRUNCATE/REFRESH MATERIALIZED VIEW/etc. against a relation that still has an open portal or cursor in the
        // same session - legitimate PG/YB rejection, not a bug.
        errors.add("because it is being used by active queries in this session");
        // Wait-on-Conflict errors
        errors.add("Wait queue operation failed");
        errors.add("yb_enable_wait_queues must be enabled");
        errors.add("Wait-on-Conflict mode requires Read Committed isolation");
        errors.add("Deadlock");
        errors.add("deadlock");
        errors.add("Statement timeout while waiting for lock");
        // Savepoint + DDL interaction
        errors.add("interleaving SAVEPOINT & DDL in transaction disallowed");
        // Timeout errors
        errors.add("canceling statement due to statement timeout");
        errors.add("canceling statement due to lock timeout");
        // Concurrent DDL: a DDL's object-lock wait runs out of statement_timeout.
        errors.add("AcquireObjectLocksGlobal");
    }

    // Legitimate rejections of a SELECT ... FOR UPDATE/NO KEY UPDATE/SHARE/KEY SHARE [OF t] [NOWAIT | SKIP LOCKED]
    // clause: DISTINCT, GROUP BY, HAVING, aggregates, window functions, set operations, SRFs in the target list, the
    // nullable side of an outer join, materialized views, and an OF table that is not in FROM.
    public static void addRowLockingErrors(ExpectedErrors errors) {
        errors.addRegexString("FOR (UPDATE|NO KEY UPDATE|SHARE|KEY SHARE) (is not allowed with|cannot be applied to)");
        errors.add("cannot lock rows in");
        errors.add("clause not found in FROM clause");
    }

    public static void addCommonExpressionErrors(ExpectedErrors errors) {
        errors.add("unsupported Unicode escape sequence");
        errors.add("could not determine interpretation of row comparison operator"); // a type with no btree ordering //
                                                                                     // JSON input with a Unicode escape
                                                                                     // the encoding cannot hold
        // Any expression may embed a TLP subquery (createSubquery), which may carry a row-locking clause.
        addRowLockingErrors(errors);
        errors.add("invalid line specification");
        // EXTRACT(field FROM x) rejects fields that the source type lacks, e.g. HOUR FROM date or DOY FROM interval.
        errors.addRegexString("unit \"[^\"]+\" not supported for type");
        errors.add("DECIMAL does not support Infinity yet");
        errors.add("DECIMAL does not support NaN yet");
        // PostgreSQL 17+ SQL/JSON functions (json_exists, json_value, json_query) reject malformed jsonpath strings.
        errors.add("of jsonpath input");
        // A JSON_TABLE scalar subquery may reference an ungrouped outer column inside GROUP BY/HAVING queries.
        errors.add("subquery uses ungrouped column");
        // covers "CASE/WHEN could not convert type", "GREATEST/LEAST could not convert type", etc.
        errors.add("could not convert type");
        errors.add("Unterminated string literal started at position");
        errors.add("non-integer constant in");
        errors.add("must appear in the GROUP BY clause or be used in an aggregate function");
        // JSONB specific errors
        errors.add("cannot extract elements from a scalar");
        errors.add("cannot extract field from a non-object");
        errors.add("cannot delete from scalar");
        errors.add("path element at position");
        errors.add("cannot index");
        errors.add("jsonb array must have even number of elements");
        errors.add("argument of json_build_object must be a string");
        errors.add("argument list must have even number of elements");
        errors.add("could not determine data type of parameter");
        errors.add("cannot call jsonb_");
        errors.add("jsonb path is not an array");
        errors.add("invalid input syntax for type json");
        errors.add("token");
        errors.add("JSON");
        errors.add("GROUP BY position");
        errors.add("must not return a set");
        errors.add("must be less");
        errors.add("must not be negative");
        errors.add("must not be empty");
        errors.add("must be type boolean");
        errors.add("must be an aggregate expression");
        errors.add("must be of type");
        errors.add("must be an integer constant");
        errors.add("must be greater");
        errors.add("must be declared");
        errors.add("must be simple column");
        errors.add("must be marked IMMUTABLE");
        errors.add("identity column type must be smallint, integer, or bigint");
        errors.add("cannot be changed");
        errors.add("cannot be less than MINVALUE");
        errors.add("cannot be greater than MAXVALUE");
        errors.add("cannot be implemented");
        errors.add("cannot be marked NOT VALID");

        errors.add("invalid byte sequence for encoding");
        errors.add("cannot convert infinity to integer");
        errors.add("cannot convert NaN to integer");
        errors.add("specified value cannot be cast to type");
        errors.add("array OID value not set when in binary upgrade mode");

        errors.add("is not a table");
        errors.add("cannot change materialized view");
        errors.add("syntax error at or near");
        errors.add("encoding conversion from");
        errors.add("does not exist");
        errors.add("is not unique");
        errors.add("is not supported");
        errors.add("This statement not supported yet");
        errors.add("not supported yet");
        errors.add("invalid reference to FROM-clause entry for table");

        errors.add("Invalid column number");
        errors.add("specified more than once");
        errors.add("character number must be positive");
        errors.add("You might need to add explicit type casts");
        // Variadic conditional functions (COALESCE / GREATEST / LEAST / CASE / NULLIF) reject mixed argument types;
        // the recursive expression generator's TEXT/BOOL/etc branches can produce operands PG treats as bytea/text[]/
        // etc., which fail resolution. Legitimate PG behavior, not a bug.
        errors.add("cannot be matched");
        errors.add("invalid regular expression");
        // SUBSTRING(x FROM 'pattern' [FOR 'escape']) regex form rejects ill-formed escape or pattern strings that
        // the fuzzer happily generates. Legitimate PG behavior.
        errors.add("invalid escape string");
        errors.add("LIKE pattern must not end with escape character");
        errors.add("could not determine which collation to use");
        errors.add("invalid input syntax for integer");
        errors.add("operator does not exist");
        errors.add("quantifier operand invalid");
        errors.add("collation mismatch");
        errors.add("collations are not supported");
        errors.add("operator is not unique");
        errors.add("is not a valid binary digit");
        errors.add("invalid hexadecimal digit");
        errors.add("invalid hexadecimal data: odd number of digits");
        errors.add("zero raised to a negative power is undefined");
        errors.add("cannot convert infinity to numeric");
        errors.add("division by zero");
        errors.add("invalid input syntax for type money");
        errors.add("invalid input syntax for type");
        errors.add("time zone");
        errors.add("not recognized");
        errors.add("cannot cast");
        errors.add("CASE types");
        errors.add("value overflows numeric format");
        errors.add("is out of range for type");
        errors.add("numeric field overflow");
        errors.add("is of type boolean but expression is of type text");
        errors.add("but default expression is of type");
        errors.add("but expression is of type");
        errors.add("CASE types text and bytea cannot be matched");
        errors.add("a negative number raised to a non-integer power yields a complex result");
        errors.add("could not determine polymorphic type because input has type unknown");
        errors.add("input of anonymous composite types is not implemented");

        // Ordering errors for types that don't have natural ordering
        errors.add("could not identify an ordering operator for type circle");
        errors.add("could not identify an ordering operator for type");
        errors.add("could not identify an equality operator for type json");
        errors.add("could not identify an equality operator for type point");
        errors.add("could not identify an equality operator for type circle");
        errors.add("could not identify an equality operator for type box");
        errors.add("could not identify an equality operator for type polygon");
        errors.add("could not identify an equality operator for type lseg");
        errors.add("could not identify an equality operator for type line");
        errors.add("could not identify an equality operator for type path");
        errors.add("cannot set path in scalar");
        errors.add("cannot delete path in scalar");
        errors.add("cannot deconstruct a scalar");
        errors.add("aggregate function calls cannot contain set-returning function calls");
        errors.add("single boolean result is expected");
        errors.add("TABLESAMPLE clause is not yet supported");
        errors.add("EXCLUDE constraint not supported yet");
        errors.add("could not find jsonpath variable");
        errors.add("syntax error at end of jsonpath input");

        addToCharFunctionErrors(errors);
        addBitStringOperationErrors(errors);
        addFunctionErrors(errors);
        addCommonRangeExpressionErrors(errors);
        addCommonRegexExpressionErrors(errors);
        addYbginErrors(errors);
    }

    public static void addToCharFunctionErrors(ExpectedErrors errors) {
        errors.add("multiple decimal points");
        errors.add("and decimal point together");
        errors.add("multiple decimal points");
        errors.add("cannot use \"S\" twice");
        errors.add("must be ahead of \"PR\"");
        errors.add("cannot use \"S\" and \"PL\"/\"MI\"/\"SG\"/\"PR\" together");
        errors.add("cannot use \"S\" and \"SG\" together");
        errors.add("cannot use \"S\" and \"MI\" together");
        errors.add("cannot use \"S\" and \"PL\" together");
        errors.add("cannot use \"PR\" and \"S\"/\"PL\"/\"MI\"/\"SG\" together");
        errors.add("is not a number");
    }

    public static void addBitStringOperationErrors(ExpectedErrors errors) {
        errors.add("cannot XOR bit strings of different sizes");
        errors.add("cannot AND bit strings of different sizes");
        errors.add("cannot OR bit strings of different sizes");
        errors.add("must be type boolean, not type text");
    }

    public static void addFunctionErrors(ExpectedErrors errors) {
        errors.add("out of valid range"); // get_bit/get_byte
        errors.add("cannot take logarithm of a negative number");
        errors.add("cannot take logarithm of zero");
        errors.add("requested character too large for encoding"); // chr
        errors.add("null character not permitted"); // chr
        errors.add("requested character not valid for encoding"); // chr
        errors.add("requested length too large"); // repeat
        errors.add("invalid memory alloc request size"); // repeat
        errors.add("encoding conversion from UTF8 to ASCII not supported"); // to_ascii
        errors.add("negative substring length not allowed"); // substr
        errors.add("invalid mask length"); // set_masklen
        errors.add("lower bound cannot equal upper bound"); // width_bucket
        errors.add("count must be greater than zero"); // width_bucket
        errors.add("cannot be NaN"); // width_bucket
        errors.add("bounds must be finite"); // width_bucket
        errors.add("function yb_hash_code"); // yb_hash_code
        errors.add("undefined datatype given to yb_hash_code");
        errors.add("unsupported datatype given to yb_hash_code");
    }

    public static void addCommonRegexExpressionErrors(ExpectedErrors errors) {
        errors.add("is not a valid hexadecimal digit");
        errors.add("malformed array literal");
    }

    public static void addCommonRangeExpressionErrors(ExpectedErrors errors) {
        errors.add("range lower bound must be less than or equal to range upper bound");
        errors.add("result of range difference would not be contiguous");
        errors.add("out of range");
        errors.add("malformed range literal");
        errors.add("result of range union would not be contiguous");
    }

    public static void addCommonInsertUpdateErrors(ExpectedErrors errors) {
        errors.add("violates partition constraint"); // a row written to a partition directly, outside its bound
        // A rule on a referenced table rewrites the foreign-key check query.
        errors.add("referential integrity query on");
        errors.add("empty WITHOUT OVERLAPS value found"); // PostgreSQL 18 temporal keys reject empty ranges
        // A table in a publication that publishes UPDATE/DELETE needs a replica identity for those commands.
        errors.add("does not have a replica identity and publishes");
        errors.add("value too long for type character");
        errors.add("bit string too long"); // a BIT(n)/BIT VARYING(n) column shorter than the written value
        errors.add("not found in view targetlist");
        errors.add("cannot perform INSERT RETURNING");
        errors.add("cannot perform UPDATE RETURNING");
        errors.add("cannot perform DELETE RETURNING");
        errors.add("You need an unconditional ON");
    }

    public static void addGroupingErrors(ExpectedErrors errors) {
        errors.add("non-integer constant in GROUP BY"); // TODO
        errors.add("must appear in the GROUP BY clause or be used in an aggregate function");
        errors.add("is not in select list");
        errors.add("aggregate functions are not allowed in GROUP BY");
        errors.add("FILTER specified, but");
    }

    public static void addWindowFunctionErrors(ExpectedErrors errors) {
        errors.add("window functions are not allowed in WHERE");
        errors.add("window functions are not allowed in HAVING");
        errors.add("window functions are not allowed in GROUP BY");
        errors.add("window function calls cannot be nested");
        errors.add("FILTER is not implemented for non-aggregate window functions");
        errors.add("frame starting from following row cannot end with current row");
        errors.add("frame end cannot be UNBOUNDED PRECEDING");
        errors.add("frame starting offset must not be negative");
        errors.add("RANGE with offset PRECEDING/FOLLOWING requires exactly one ORDER BY column");
        errors.add("window functions are not allowed in functions in FROM");
        errors.add("GROUPS mode requires an ORDER BY clause");
        errors.add("window function requires an OVER clause");
        errors.add("column must appear in the GROUP BY clause or be used in an aggregate function");
    }

    public static void addCTEErrors(ExpectedErrors errors) {
        errors.add("WITH query name");
        errors.add("specified more than once");
        errors.add("recursive query");
        errors.add("recursive reference to query");
        errors.add("WITH clause containing a data-modifying statement must be at the top level");
        errors.add("does not have the form non-recursive-term UNION");
        errors.add("relation");
    }

    public static void addSetOperationErrors(ExpectedErrors errors) {
        errors.add("each UNION query must have the same number of columns");
        errors.add("each INTERSECT query must have the same number of columns");
        errors.add("each EXCEPT query must have the same number of columns");
        errors.add("UNION types");
        errors.add("cannot be matched");
        errors.add("could not find a function to convert type");
        errors.add("could not convert type");
        errors.add("set-returning functions are not allowed in");
        errors.add("FOR UPDATE is not allowed with UNION/INTERSECT/EXCEPT");
        errors.add("ORDER BY position");
        errors.add("is ambiguous");
        errors.add("INTERSECT or EXCEPT member statement cannot refer to other relations of same query level");
    }

    public static void addViewErrors(ExpectedErrors errors) {
        addRowLockingErrors(errors); // view bodies come from YSQLRandomQueryGenerator, which may add FOR UPDATE etc.
        errors.add("already exists");
        errors.add("cannot drop columns from view");
        errors.add("non-integer constant in ORDER BY"); // TODO
        errors.add("for SELECT DISTINCT, ORDER BY expressions must appear in select list"); // TODO
        errors.add("cannot change data type of view column");
        errors.add("specified more than once"); // TODO
        errors.add("materialized views must not use temporary");
        errors.add("no collation was derived for column"); // a materialized view column of conflicting collations
        errors.add("does not have the form non-recursive-term UNION [ALL] recursive-term");
        errors.add("is not a view");
        errors.add("non-integer constant in DISTINCT ON");
        errors.add("SELECT DISTINCT ON expressions must match initial ORDER BY expressions");
    }

    public static void addYbginErrors(ExpectedErrors errors) {
        errors.add("unsupported ybgin index scan");
        errors.add("ybgin index method cannot use more than one required scan entry");
        errors.add("index method does not support");
    }

    public static void addSubqueryErrors(ExpectedErrors errors) {
        errors.add("more than one row returned by a subquery used as an expression");
        errors.add("subquery must return only one column");
        errors.add("subquery has too many columns");
    }

    public static void addGroupingSetsErrors(ExpectedErrors errors) {
        errors.add("GROUPING function is not allowed here");
        errors.add("arguments to GROUPING must be grouping expressions");
    }

    public static void addOrderedSetAggregateErrors(ExpectedErrors errors) {
        errors.add("WITHIN GROUP is required");
        errors.add("function requires WITHIN GROUP");
        errors.add("percentile value");
    }

    public static void addSavepointErrors(ExpectedErrors errors) {
        errors.add("SAVEPOINT can only be used in transaction blocks");
        errors.add("no such savepoint");
        errors.add("does not exist");
    }

    public static void addCursorErrors(ExpectedErrors errors) {
        errors.add("DECLARE CURSOR can only be used in transaction blocks");
        errors.add("cursor can only scan forward");
        errors.add("already in use");
        errors.add("is not open");
        errors.add("no such cursor");
        errors.add("portal");
        errors.add("no result set");
    }

    public static void addPreparedStatementErrors(ExpectedErrors errors) {
        errors.add("prepared statement");
        errors.add("wrong number of parameters");
        errors.add("could not determine data type of parameter");
        errors.add("there is no parameter");
    }

    public static void addDomainErrors(ExpectedErrors errors) {
        errors.add("is not a domain");
        errors.add("column \"value\" not found");
        errors.add("violates check constraint");
    }

    public static void addTypeErrors(ExpectedErrors errors) {
        errors.add("is not a composite type");
        errors.add("cannot be made a member of itself");
    }

    public static void addTriggerErrors(ExpectedErrors errors) {
        errors.add("Triggers are not yet supported");
        errors.add("Triggers are not supported yet");
        errors.add("trigger function");
        errors.add("must be declared as a function");
        errors.add("function does not return");
        errors.add("cannot create trigger");
    }

    public static void addUserFunctionErrors(ExpectedErrors errors) {
        errors.add("cannot change return type");
        errors.add("cannot change name of input parameter");
        errors.add("is not a function");
        errors.add("could not find a function");
        errors.add("function result type must be");
        errors.add("return type mismatch");
        errors.add("cannot determine result data type");
    }

    public static void addPolicyErrors(ExpectedErrors errors) {
        errors.add("row-level security");
        errors.add("row level security");
        errors.add("new row violates row-level security");
    }

    public static void addRuleErrors(ExpectedErrors errors) {
        errors.add("rules on SELECT");
        errors.add("cannot have RETURNING");
        errors.add("is not a view");
    }

    public static void addLockErrors(ExpectedErrors errors) {
        errors.add("LOCK TABLE can only be used in transaction blocks");
        errors.add("cannot be locked");
        errors.add("deadlock detected");
    }
}
