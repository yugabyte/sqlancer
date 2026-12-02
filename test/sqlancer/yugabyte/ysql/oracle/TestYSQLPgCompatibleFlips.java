package sqlancer.yugabyte.ysql.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import sqlancer.yugabyte.amp.YugabyteAmpProvider;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLColumn;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLDataType;
import sqlancer.yugabyte.ysql.YSQLSchema.YSQLTable;

public class TestYSQLPgCompatibleFlips {

    private static final String[][] FLIPS = { { "enable_seqscan=off" }, { "yb_enable_cbo=off" },
            { "max_parallel_workers_per_gather=2", "yb_parallel_range_rows=1" } };
    private static final String[][] PG_ONLY = { { "enable_memoize=off" } };

    @Test
    public void yugabyteModeKeepsEveryFlip() {
        List<String[]> flips = YSQLScanGUCOracle.flipsFor(FLIPS, PG_ONLY, false);
        assertEquals(3, flips.size());
    }

    // A flip that sets any yb_ parameter would only fail with "unrecognized configuration parameter" on PostgreSQL.
    @Test
    public void pgModeDropsYugabyteFlipsAndAddsPgOnes() {
        List<String[]> flips = YSQLScanGUCOracle.flipsFor(FLIPS, PG_ONLY, true);
        assertEquals(2, flips.size());
        assertEquals("enable_seqscan=off", flips.get(0)[0]);
        assertEquals("enable_memoize=off", flips.get(1)[0]);
        assertTrue(flips.stream().flatMap(Arrays::stream).noneMatch(a -> a.startsWith("yb_")));
    }

    @Test
    public void skipBindingFlipAvoidsHashCodeQueries() {
        List<String[]> flips = List.of(new String[] { "enable_seqscan=off" },
                new String[] { YSQLScanGUCOracle.SKIP_BINDING_SCAN_KEYS });
        List<YSQLTable> buckets = List.of(new YSQLTable("t1", List.of(new YSQLColumn("c0", YSQLDataType.INT)),
                List.of(), YSQLTable.TableType.STANDARD, List.of(), false, false));
        assertEquals(1, YSQLScanGUCOracle.flipsForQuery(flips, "SELECT DISTINCT t1.c1 FROM t1*", buckets).size());
        assertEquals(1, YSQLScanGUCOracle
                .flipsForQuery(flips, "SELECT c0 FROM t0 WHERE yb_hash_code(t0.c0) >= 1", buckets).size());
        assertEquals(2, YSQLScanGUCOracle.flipsForQuery(flips, "SELECT t10.c0 FROM t10", buckets).size());
    }

    @Test
    public void ampProviderIsNamedAmp() {
        assertEquals("amp", new YugabyteAmpProvider().getDBMSName());
    }

    @Test
    public void parallelFunctionsCountRowsAboveTheCommittedKeys() {
        String bulk = YSQLScanGUCOracle.functionBody(false);
        String loop = YSQLScanGUCOracle.functionBody(true);
        assertTrue(bulk.contains("ypw.f_bulk") && bulk.contains("PERFORM * FROM ypw.t WHERE k > 1000"));
        assertTrue(loop.contains("ypw.f_loop") && loop.contains("count(*) INTO cnt FROM ypw.t WHERE k > 1000"));
    }
}
