package ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.rest;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.serde.annotation.Serdeable;

@Controller("/api/v1/health")
public class HealthController {

    @Serdeable
    public record HealthResponse(String status, String service) {}

    @Get
    public HttpResponse<HealthResponse> health() {
        return HttpResponse.ok(new HealthResponse("UP", "match-analytics-service"));
    }
}
