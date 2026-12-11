package ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.rest;

import io.micronaut.http.HttpStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: Analytics HealthController (DB check 200 / 503)")
class HealthControllerTest {

    @Test
    @DisplayName("GIVEN reachable database WHEN health() called THEN returns 200 OK with database UP")
    void shouldReturn200WhenDatabaseIsReachable() throws Exception {
        DataSource dataSource = Mockito.mock(DataSource.class);
        Connection conn = Mockito.mock(Connection.class);
        PreparedStatement ps = Mockito.mock(PreparedStatement.class);
        ResultSet rs = Mockito.mock(ResultSet.class);

        when(dataSource.getConnection()).thenReturn(conn);
        when(conn.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true);

        var controller = new HealthController(dataSource);
        var response = controller.health();

        assertEquals(HttpStatus.OK, response.getStatus());
        assertNotNull(response.body());
        assertEquals("UP", response.body().status());
        assertEquals("match-analytics-service", response.body().service());
        assertEquals("UP", response.body().database());
    }

    @Test
    @DisplayName("GIVEN unreachable database WHEN health() called THEN returns 503 Service Unavailable with status DOWN and database DOWN")
    void shouldReturn503WhenDatabaseIsUnreachable() throws Exception {
        DataSource dataSource = Mockito.mock(DataSource.class);
        when(dataSource.getConnection())
            .thenThrow(new SQLException("Connection refused to postgres://secret-user:secret-pass@db:5433"));

        var controller = new HealthController(dataSource);
        var response = controller.health();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatus());
        assertNotNull(response.body());
        assertEquals("DOWN", response.body().status());
        assertEquals("match-analytics-service", response.body().service());
        assertEquals("DOWN", response.body().database());
    }
}
