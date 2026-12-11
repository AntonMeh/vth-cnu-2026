package ua.cdu.edu.fotius.fspm.valorant.roster.infrastructure.rest;

import io.micronaut.http.HttpStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Unit Tests: Roster HealthController (DB check 200 / 503)")
class HealthControllerTest {

    @Test
    @DisplayName("GIVEN reachable database WHEN health() called THEN returns 200 OK with database UP")
    void shouldReturn200WhenDatabaseIsReachable() {
        DataSource healthyDataSource = stubDataSource(true);
        var controller = new HealthController(healthyDataSource);

        var response = controller.health();

        assertEquals(HttpStatus.OK, response.getStatus());
        assertNotNull(response.body());
        assertEquals("UP", response.body().status());
        assertEquals("roster-service", response.body().service());
        assertEquals("UP", response.body().database());
    }

    @Test
    @DisplayName("GIVEN unreachable database WHEN health() called THEN returns 503 Service Unavailable with status DOWN and database DOWN")
    void shouldReturn503WhenDatabaseIsUnreachable() {
        DataSource failingDataSource = stubDataSource(false);
        var controller = new HealthController(failingDataSource);

        var response = controller.health();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatus());
        assertNotNull(response.body());
        assertEquals("DOWN", response.body().status());
        assertEquals("roster-service", response.body().service());
        assertEquals("DOWN", response.body().database());
    }

    private static DataSource stubDataSource(boolean healthy) {
        ClassLoader cl = DataSource.class.getClassLoader();
        ResultSet rs = (ResultSet) Proxy.newProxyInstance(cl, new Class<?>[]{ResultSet.class}, (p, m, args) -> {
            if ("next".equals(m.getName())) return true;
            return null;
        });
        PreparedStatement ps = (PreparedStatement) Proxy.newProxyInstance(cl, new Class<?>[]{PreparedStatement.class}, (p, m, args) -> {
            if ("executeQuery".equals(m.getName())) return rs;
            return null;
        });
        Connection conn = (Connection) Proxy.newProxyInstance(cl, new Class<?>[]{Connection.class}, (p, m, args) -> {
            if ("prepareStatement".equals(m.getName())) return ps;
            return null;
        });
        return (DataSource) Proxy.newProxyInstance(cl, new Class<?>[]{DataSource.class}, (p, m, args) -> {
            if ("getConnection".equals(m.getName())) {
                if (!healthy) {
                    throw new SQLException("Connection refused to postgres://secret-user:secret-pass@db:5432");
                }
                return conn;
            }
            return null;
        });
    }
}
