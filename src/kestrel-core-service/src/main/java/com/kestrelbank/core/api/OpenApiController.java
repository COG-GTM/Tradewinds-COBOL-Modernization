package com.kestrelbank.core.api;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.yaml.snakeyaml.Yaml;

/** Serves the committed OpenAPI 3 contract (src/main/resources/openapi.yaml). */
@RestController
public class OpenApiController {

    private final String yaml;
    private final Map<String, Object> spec;

    public OpenApiController() throws IOException {
        try (InputStream in = new ClassPathResource("openapi.yaml").getInputStream()) {
            this.yaml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        this.spec = new Yaml().load(yaml);
    }

    @GetMapping(value = "/v3/api-docs", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> json() {
        return spec;
    }

    @GetMapping(value = "/v3/api-docs.yaml", produces = "application/yaml")
    public String yaml() {
        return yaml;
    }
}
