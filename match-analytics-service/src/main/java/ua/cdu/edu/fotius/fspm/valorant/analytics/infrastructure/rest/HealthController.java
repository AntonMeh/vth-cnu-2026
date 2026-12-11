package ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.rest;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import io.micronaut.serde.annotation.Serdeable;
import jakarta.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

@Controller("/api/v1/health")
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);
    private static final String SERVICE_NAME = "match-analytics-service";

    private final DataSource dataSource;

    @Inject
    public HealthController(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Serdeable
    public record HealthResponse(String status, String service, String database) {}

    @ExecuteOn(TaskExecutors.BLOCKING)
    @Get
    public HttpResponse<HealthResponse> health() {
        if (isDatabaseReachable()) {
            return HttpResponse.ok(new HealthResponse("UP", SERVICE_NAME, "UP"));
        }
        return HttpResponse.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(new HealthResponse("DOWN", SERVICE_NAME, "DOWN"));
    }

    private boolean isDatabaseReachable() {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT 1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next();
        } catch (Exception e) {
            log.warn("Health check failed for {}: database unreachable", SERVICE_NAME);
            return false;
        }
    }
}
