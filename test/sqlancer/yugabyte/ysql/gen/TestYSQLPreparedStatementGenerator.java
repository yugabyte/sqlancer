package sqlancer.yugabyte.ysql.gen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class TestYSQLPreparedStatementGenerator {

    @Test
    public void executeOfPreparedInsertExpectsInsertErrors() {
        assertTrue(YSQLPreparedStatementGenerator.expectedErrors()
                .errorIsExpected("ERROR: new row for relation \"t6\" violates partition constraint"));
    }
}
