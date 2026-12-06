package sqlancer.yugabyte.ysql;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import sqlancer.common.query.ExpectedErrors;

public class TestYSQLViewErrors {

    @Test
    public void materializedViewOfConflictingCollationsIsExpected() {
        ExpectedErrors errors = new ExpectedErrors();
        YSQLErrors.addViewErrors(errors);
        assertTrue(
                errors.errorIsExpected("ERROR: no collation was derived for column \"c1\" with collatable type text"));
    }

    @Test
    public void materializedViewOverTemporaryRelationIsExpected() {
        ExpectedErrors errors = new ExpectedErrors();
        YSQLErrors.addViewErrors(errors);
        assertTrue(errors.errorIsExpected("ERROR: materialized views must not use temporary tables or views"));
        assertTrue(errors.errorIsExpected("ERROR: materialized views must not use temporary objects"));
    }
}
