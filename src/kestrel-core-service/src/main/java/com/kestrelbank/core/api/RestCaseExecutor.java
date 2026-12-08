package com.kestrelbank.core.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kestrelbank.core.KestrelProperties;
import com.kestrelbank.core.cics.CicsTaskRunner;
import com.kestrelbank.core.cics.ProgramRegistry;
import com.kestrelbank.core.cics.TaskEnvironment;
import com.kestrelbank.core.parity.ParityCase;
import com.kestrelbank.core.parity.ParityCaseExecutor;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServer;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.DelegatingWebMvcConfiguration;

/**
 * Parity mode "rest": sends a case's HTTP request (parity/cases/rest) to the REST API and reports
 * {@code commarea_out} = {http_status, body, program_commarea}, plus the ABEND and trace events of the
 * program task the request started. The parity runner starts without a web server, so the API is
 * served for the run by an embedded Tomcat on a random local port.
 */
@Component
public class RestCaseExecutor implements ParityCaseExecutor, DisposableBean {

    private final ApplicationContext context;
    private final ProgramGateway gateway;
    private final ProgramRegistry registry;
    private final KestrelProperties props;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newHttpClient();
    private WebServer server;
    private String baseUrl;

    public RestCaseExecutor(ApplicationContext context, ProgramGateway gateway, ProgramRegistry registry,
            KestrelProperties props, ObjectMapper mapper) {
        this.context = context;
        this.gateway = gateway;
        this.registry = registry;
        this.props = props;
        this.mapper = mapper;
    }

    @Override
    public String mode() {
        return "rest";
    }

    @Override
    public boolean isPorted(ParityCase parityCase) {
        return registry.find(parityCase.program()).isPresent();
    }

    @Override
    public Map<String, Object> execute(ParityCase c) {
        Map<String, String> env = c.env() == null ? Map.of() : c.env();
        TaskEnvironment taskEnv = new TaskEnvironment(
                env.containsKey("CBSA_FIXED_TIME") ? Instant.parse(env.get("CBSA_FIXED_TIME")) : props.fixedTime(),
                env.containsKey("CBSA_RANDOM_SEED") ? Long.parseLong(env.get("CBSA_RANDOM_SEED")) : props.randomSeed(),
                env.containsKey("CBSA_TASKN") ? Long.parseLong(env.get("CBSA_TASKN")) : props.taskNumber());
        Map<String, Object> in = c.commareaIn();
        try {
            String path = String.valueOf(in.get("path"));
            if (!path.startsWith("/") || path.startsWith("//")) {
                throw new IllegalArgumentException("REST case path must be server-relative: " + path);
            }
            String body = in.get("body") == null ? "" : mapper.writeValueAsString(in.get("body"));
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                    .header("Content-Type", "application/json")
                    .method((String) in.get("method"), in.get("body") == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(body))
                    .build();
            List<HttpResponse<String>> response = new ArrayList<>();
            List<CicsTaskRunner.TaskOutcome> tasks = gateway.capture(taskEnv, () -> {
                try {
                    response.add(http.send(request, HttpResponse.BodyHandlers.ofString()));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            });
            Map<String, Object> commareaOut = new LinkedHashMap<>();
            commareaOut.put("http_status", response.get(0).statusCode());
            commareaOut.put("body", response.get(0).body().isEmpty() ? null
                    : mapper.readValue(response.get(0).body(), Object.class));
            commareaOut.put("program_commarea", tasks.size() == 1 ? tasks.get(0).result().commarea().asMap()
                    : tasks.stream().map(t -> t.result().commarea().asMap()).toList());
            List<List<String>> events = new ArrayList<>();
            tasks.forEach(t -> events.addAll(t.events()));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("commarea_out", commareaOut);
            out.put("abend", tasks.size() == 1 ? tasks.get(0).result().abend() : null);
            out.put("events", events);
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private synchronized String baseUrl() {
        if (baseUrl != null) {
            return baseUrl;
        }
        if (context instanceof WebServerApplicationContext web && web.getWebServer() != null) {
            baseUrl = "http://127.0.0.1:" + web.getWebServer().getPort();
            return baseUrl;
        }
        AnnotationConfigWebApplicationContext api = new AnnotationConfigWebApplicationContext();
        api.setParent(context);
        api.register(DelegatingWebMvcConfiguration.class, CustomerController.class, AccountController.class,
                BankInfoController.class, ProcessedTransactionController.class, ApiExceptionHandler.class);
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(0);
        factory.setAddress(java.net.InetAddress.getLoopbackAddress());
        server = factory.getWebServer(servletContext -> {
            api.setServletContext(servletContext);
            api.refresh();
            var dispatcher = servletContext.addServlet("kestrel-api", new DispatcherServlet(api));
            dispatcher.addMapping("/");
            dispatcher.setLoadOnStartup(1);
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getPort();
        return baseUrl;
    }

    /** The parity run is over once the application is ready (runners done): free the port and non-daemon threads. */
    @EventListener(ApplicationReadyEvent.class)
    @Override
    public synchronized void destroy() {
        if (server != null) {
            server.stop();
            server.destroy();
            server = null;
            baseUrl = null;
        }
    }
}
