package io.github.neherim.ruslo.admin.browser;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.Tracing;
import com.microsoft.playwright.options.AriaRole;
import io.github.neherim.ruslo.admin.dev.process.OrderProcessDefinition;
import io.github.neherim.ruslo.admin.dev.process.OrderProcessDefinition.State;
import io.github.neherim.ruslo.admin.dev.process.SupportTicketProcessDefinition;
import io.github.neherim.ruslo.core.api.ProcessEngine;
import io.github.neherim.ruslo.core.api.ProcessEngineAdmin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminUiBrowserTest {
    private static final String ORDER_KEY = "browser-order";
    private static final String TICKET_KEY = "browser-ticket";

    @Test
    void returnsToTheFilteredProcessList(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, orderId) -> {
            page.navigate(baseUrl + "/");
            assertThat(page.locator(".breadcrumbs [aria-current=page]")).hasText("Dashboard");
            page.locator("nav[aria-label=Main]").getByRole(AriaRole.LINK,
                    new Locator.GetByRoleOptions().setName("Processes").setExact(true)).click();
            assertThat(processRow(page, TICKET_KEY)).isVisible();

            Locator typeFilter = page.locator("#type-filter");
            Response stateOptions = page.waitForResponse(
                    response -> path(response).endsWith("/htmx/definitions/state-options"),
                    () -> typeFilter.selectOption("ORDER"));
            assertEquals(200, stateOptions.status());
            assertThat(page.locator("#state-filter option[value=WAITING_FOR_PAYMENT]")).hasCount(1);

            page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Search").setExact(true)).click();
            assertThat(processRow(page, TICKET_KEY)).hasCount(0);
            assertThat(processRow(page, ORDER_KEY)).isVisible();
            String filteredUrl = page.url();
            assertTrue(URI.create(filteredUrl).getQuery().contains("typeName=ORDER"), filteredUrl);

            openOrder(page, orderId);
            page.locator(".breadcrumbs").getByRole(AriaRole.LINK,
                    new Locator.GetByRoleOptions().setName("Processes").setExact(true)).click();

            assertThat(page).hasURL(filteredUrl);
            assertThat(typeFilter).hasValue("ORDER");
            assertThat(processRow(page, ORDER_KEY)).isVisible();
            assertThat(processRow(page, TICKET_KEY)).hasCount(0);
        });
    }

    @Test
    void preservesDetailsStateAcrossPollingRefresh(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, orderId) -> {
            page.navigate(baseUrl + "/processes");
            Response graph = page.waitForResponse(
                    response -> path(response).endsWith("/api/definitions/ORDER/graph"),
                    () -> openOrder(page, orderId));
            assertEquals(200, graph.status());
            waitForCurrentDiagramState(page, State.WAITING_FOR_PAYMENT);

            Locator customer = page.locator("[data-variable-name=customer] details");
            customer.locator("summary").click();
            assertThat(customer.locator("pre")).containsText("Ada Lovelace");
            assertThat(customer.locator("pre")).isVisible();
            page.locator("label[for=tab-timers]").click();
            assertThat(page.locator("[data-tab=timers]")).isVisible();
            page.locator("label[for=tab-history]").click();
            assertThat(page.locator("[data-tab=history]")).isVisible();
            assertThat(page.locator("[data-tab=vars]")).isHidden();

            Viewport original = diagramViewport(page);
            page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Zoom in").setExact(true)).click();
            Viewport zoomed = diagramViewport(page);
            assertTrue(zoomed.zoom() > original.zoom(), "Zoom in must increase the diagram scale");
            assertTrue(zoomed.x() != original.x() || zoomed.y() != original.y(),
                    "Zooming around the center must move the viewport");

            String detailsPath = "/ruslo/htmx/processes/" + orderId + "/details";
            long initialRevision = engine.findProcessRevision(orderId).orElseThrow();
            Response refresh = page.waitForResponse(
                    response -> isPoll(response, detailsPath, initialRevision) && response.status() == 200,
                    () -> engine.moveProcessToState(orderId, State.MANUAL_REVIEW));
            assertTrue(refresh.text().contains("MANUAL_REVIEW"));
            assertThat(page.locator("#metadata-panel").getByText("MANUAL_REVIEW",
                    new Locator.GetByTextOptions().setExact(true))).isVisible();
            waitForCurrentDiagramState(page, State.MANUAL_REVIEW);
            assertThat(page.locator("#tab-history")).isChecked();
            assertThat(page.locator("[data-tab=history]")).isVisible();
            assertThat(page.locator("[data-history-state=MANUAL_REVIEW]")).isVisible();
            assertEquals(zoomed, diagramViewport(page));

            page.locator("label[for=tab-vars]").click();
            assertThat(customer.locator("pre")).isVisible();
            long refreshedRevision = engine.findProcessRevision(orderId).orElseThrow();
            Response unchanged = page.waitForResponse(
                    response -> isPoll(response, detailsPath, refreshedRevision), () -> {});
            assertEquals(204, unchanged.status());
        });
    }

    private static Locator processRow(Page page, String businessKey) {
        return page.locator(".process-row").filter(new Locator.FilterOptions().setHas(
                page.getByText(businessKey, new Page.GetByTextOptions().setExact(true))));
    }

    private static void openOrder(Page page, UUID orderId) {
        processRow(page, ORDER_KEY).locator("a.process-id").click();
        assertThat(page).hasURL(Pattern.compile("/processes/" + orderId + "(?:\\?|$)"));
        assertThat(page.locator("#metadata-panel").getByText(ORDER_KEY,
                new Locator.GetByTextOptions().setExact(true))).isVisible();
    }

    private static String path(Response response) {
        return URI.create(response.url()).getPath();
    }

    private static boolean isPoll(Response response, String path, long revision) {
        URI url = URI.create(response.url());
        return path.equals(url.getPath()) && ("since=" + revision).equals(url.getQuery());
    }

    private static void waitForCurrentDiagramState(Page page, State state) {
        assertThat(page.locator("#diagram-canvas canvas").first()).isVisible();
        // Inspect the Cytoscape instance attached by the bundled library to confirm its redraw completed.
        page.waitForFunction("""
                state => document.getElementById('diagram-canvas')?._cyreg?.cy
                    ?.getElementById(state).hasClass('current')
                """, state.name()).dispose();
    }

    private static Viewport diagramViewport(Page page) {
        var values = (Map<?, ?>) page.locator("#diagram-canvas").evaluate("""
                canvas => {
                    const cy = canvas._cyreg.cy;
                    const {x, y} = cy.pan();
                    return {zoom: cy.zoom(), x, y};
                }
                """);
        return new Viewport(((Number) values.get("zoom")).doubleValue(),
                ((Number) values.get("x")).doubleValue(), ((Number) values.get("y")).doubleValue());
    }

    private static void withBrowser(TestInfo test, BrowserScenario scenario) {
        try (var app = new SpringApplicationBuilder(BrowserApplication.class).run(
                "--server.address=127.0.0.1",
                "--server.port=0",
                "--spring.datasource.url=jdbc:h2:mem:admin-ui-browser-" + UUID.randomUUID(),
                "--spring.h2.console.enabled=false",
                "--ruslo.admin-ui.enabled=true",
                "--ruslo.dispatcher.enabled=false");
             Playwright playwright = Playwright.create();
             Browser browser = playwright.chromium().launch();
             BrowserContext context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1440, 1000))) {
            var engine = app.getBean(ProcessEngine.class);
            var admin = app.getBean(ProcessEngineAdmin.class);
            UUID orderId = engine.newProcess(OrderProcessDefinition.TYPE)
                    .businessKey(ORDER_KEY)
                    .variable("customer", Map.of("name", "Ada Lovelace"))
                    .start();
            admin.moveProcessToState(orderId, State.WAITING_FOR_PAYMENT);
            engine.newProcess(SupportTicketProcessDefinition.TYPE).businessKey(TICKET_KEY).start();
            int port = ((WebServerApplicationContext) app).getWebServer().getPort();

            Page page = context.newPage();
            context.tracing().start(new Tracing.StartOptions().setScreenshots(true).setSnapshots(true));
            try {
                scenario.run(page, "http://127.0.0.1:" + port + "/ruslo", admin, orderId);
            } catch (RuntimeException | AssertionError failure) {
                Path trace = Path.of("target", "browser-test-artifacts",
                        test.getTestMethod().orElseThrow().getName() + ".zip");
                try {
                    context.tracing().stop(new Tracing.StopOptions().setPath(trace));
                } catch (RuntimeException tracingFailure) {
                    failure.addSuppressed(tracingFailure);
                }
                throw failure;
            }
            context.tracing().stop();
        }
    }

    @FunctionalInterface
    private interface BrowserScenario {
        void run(Page page, String baseUrl, ProcessEngineAdmin engine, UUID orderId);
    }

    private record Viewport(double zoom, double x, double y) {}

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({OrderProcessDefinition.class, SupportTicketProcessDefinition.class})
    static class BrowserApplication {}
}
