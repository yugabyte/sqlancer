package sqlancer.yugabyte.ysql.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import sqlancer.MainOptions;
import sqlancer.Randomly;
import sqlancer.yugabyte.ysql.YSQLGlobalState;
import sqlancer.yugabyte.ysql.YSQLOptions;
import sqlancer.yugabyte.ysql.YSQLProvider;
import sqlancer.yugabyte.ysql.YSQLProvider.Action;

public class TestYSQLNotifyGenerator {

    private static final String BOOTSTRAP_ERROR = "ERROR: creating internal objects for LISTEN/NOTIFY, please try after a few seconds";

    @Test
    public void listenNotifyExpectsBootstrapError() {
        YSQLGlobalState state = state(true);
        assertTrue(YSQLNotifyGenerator.createNotify(state).getExpectedErrors().errorIsExpected(BOOTSTRAP_ERROR));
        assertTrue(YSQLNotifyGenerator.createListen().getExpectedErrors().errorIsExpected(BOOTSTRAP_ERROR));
        assertTrue(YSQLNotifyGenerator.createUnlisten().getExpectedErrors().errorIsExpected(BOOTSTRAP_ERROR));
    }

    @Test
    public void listenNotifyRunsOnlyWhenServerEnablesIt() {
        assertEquals(0, maxPerformed(state(false)));
        assertTrue(maxPerformed(state(true)) > 0, "LISTEN/NOTIFY never scheduled while enabled");
    }

    private static int maxPerformed(YSQLGlobalState state) {
        int max = 0;
        for (int i = 0; i < 200; i++) {
            for (Action a : new Action[] { Action.NOTIFY, Action.LISTEN, Action.UNLISTEN }) {
                max = Math.max(max, YSQLProvider.mapActions(state, a));
            }
        }
        return max;
    }

    private static YSQLGlobalState state(boolean listenNotify) {
        YSQLGlobalState state = new YSQLGlobalState() {
            @Override
            public boolean isListenNotifyEnabled() {
                return listenNotify;
            }
        };
        state.setRandomly(new Randomly(0));
        state.setMainOptions(new MainOptions());
        state.setDbmsSpecificOptions(new YSQLOptions());
        return state;
    }
}
