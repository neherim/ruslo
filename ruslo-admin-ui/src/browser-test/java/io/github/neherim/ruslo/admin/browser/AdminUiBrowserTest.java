package io.github.neherim.ruslo.admin.browser;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.Tracing;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.ReducedMotion;
import io.github.neherim.ruslo.admin.dev.process.OrderProcessDefinition;
import io.github.neherim.ruslo.admin.dev.process.OrderProcessDefinition.State;
import io.github.neherim.ruslo.admin.dev.process.SupportTicketProcessDefinition;
import io.github.neherim.ruslo.core.api.ProcessEngine;
import io.github.neherim.ruslo.core.api.ProcessEngineAdmin;
import io.github.neherim.ruslo.core.api.ProcessEngineEmulator;
import io.github.neherim.ruslo.core.api.definition.ErrorResult;
import io.github.neherim.ruslo.core.api.definition.ProcessDefinition;
import io.github.neherim.ruslo.core.api.definition.ProcessState;
import io.github.neherim.ruslo.core.api.definition.ProcessType;
import io.github.neherim.ruslo.core.api.view.ProcessStatus;
import io.github.neherim.ruslo.core.api.definition.VariableType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.support.GenericApplicationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminUiBrowserTest {
    private static final String ORDER_KEY = "browser-order";
    private static final String TICKET_KEY = "browser-ticket";
    private static final JsonMapper EXACT_JSON = JsonMapper.builder()
        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
        .build();

    @Test
    void rejectsInvalidSearchAndRecoversWithEnter(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, admin, orderId) -> {
            page.navigate(baseUrl + "/processes");
            String initial = page.url();
            var id = page.locator("input[name=processId]");
            assertThat(processRow(page, ORDER_KEY)).isVisible();
            id.fill("abc");
            id.press("Enter");
            assertThat(page.locator("#process-results")).containsText("Enter a valid UUID");
            assertThat(id).isFocused();
            assertThat(id).hasAttribute("aria-invalid", "true");
            assertThat(processRow(page, ORDER_KEY)).hasCount(0);
            assertThat(page).hasURL(initial);
            id.fill(orderId.toString());
            id.press("Enter");
            assertThat(processRow(page, ORDER_KEY)).isVisible();
            assertThat(processRow(page, TICKET_KEY)).hasCount(0);
            assertThat(id).not().hasAttribute("aria-invalid", "true");
        });
    }

    @Test
    void keepsExactDatesDuringPagingAndReportsNetworkFailure(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, admin, orderId) -> {
            String cutoff = "2100-05-01T12:02:55.123Z";
            page.navigate(baseUrl + "/processes?nextRunAtTo=" + cutoff + "&timeZone=Europe/Moscow&limit=1");
            assertThat(page.locator("input[name=nextRunAtTo]")).hasValue("2100-05-01T15:02:55.123");
            assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName(
                    Pattern.compile("Remove Next run to")))).isVisible();
            var next = page.locator("[data-page-action=next]");
            next.click();
            assertThat(page).hasURL(Pattern.compile(".*offset=1.*"));
            assertTrue(URI.create(page.url()).getQuery().contains("nextRunAtTo=" + cutoff));
            assertThat(page.locator(".result-range")).hasText("Rows 2–2");

            page.goBack();
            assertThat(page.locator(".result-range")).hasText("Rows 1–1");
            page.goForward();
            assertThat(page.locator(".result-range")).hasText("Rows 2–2");

            page.route("**/ruslo/processes?*", route -> route.abort());
            page.locator("#filters button[type=submit]").click();
            assertThat(page.locator(".search-failure")).isVisible();
            assertThat(page.locator(".result-range")).hasText("Rows 2–2");
            page.unroute("**/ruslo/processes?*");

            page.locator("details.advanced summary").click();
            page.locator("input[name=nextRunAtTo]").fill("2100-05-01T15:00");
            page.locator("#filters button[type=submit]").click();
            assertThat(page.locator(".applied-filters")).containsText("2100-05-01T12:00:00Z");
            page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName(
                    Pattern.compile("Remove Next run to"))).click();
            assertThat(page.locator("input[name=nextRunAtTo]")).hasValue("");
            assertThat(page.locator(".applied-filters")).hasCount(0);
            String businessKey = "заказ + & %";
            engine.newProcess(OrderProcessDefinition.TYPE).businessKey(businessKey).start();
            page.navigate(baseUrl + "/processes?businessKey="
                    + URLEncoder.encode(businessKey, StandardCharsets.UTF_8)
                    + "&nextRunAtFrom=2000-01-01T00:00:00Z&createdAtFrom=2000-01-01T00:00:00Z"
                    + "&createdAtTo=2100-01-01T00:00:00Z&timeZone=UTC");
            assertThat(processRow(page, businessKey)).isVisible();
            assertThat(page.locator(".applied-filters")).containsText("Created to: 2100-01-01T00:00:00Z");
            page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName(
                    Pattern.compile("Remove Next run from"))).click();
            assertThat(page.locator("input[name=businessKey]")).hasValue(businessKey);
            assertThat(processRow(page, businessKey)).isVisible();
            assertThat(page.locator(".applied-filters")).containsText("Business key: " + businessKey);
            assertTrue(URI.create(page.url()).getRawQuery().contains("%2B%20%26%20%25"));
        });
    }

    @Test
    void keepsListHeadersVisibleInsideTheScrollableTable(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, admin, orderId) -> {
            for (int index = 0; index < 49; index++) {
                engine.newProcess(OrderProcessDefinition.TYPE)
                    .businessKey("long-business-key-".repeat(12) + index)
                    .start();
            }
            page.navigate(baseUrl + "/processes");
            assertThat(page.locator(".result-range")).hasText("Rows 1–50");
            page.emulateMedia(new Page.EmulateMediaOptions().setReducedMotion(ReducedMotion.REDUCE));
            for (int[] viewport : new int[][] {{390, 844}, {1280, 800}, {1600, 1000}}) {
                page.setViewportSize(viewport[0], viewport[1]);
                for (String theme : List.of("light", "dark")) {
                    page.evaluate("theme => document.documentElement.dataset.theme = theme", theme);
                    var geometry = (Map<?, ?>) page.locator("#process-results .table-wrap").evaluate("""
                            table => {
                                table.scrollTop = 300;
                                const header = table.querySelector('th').getBoundingClientRect();
                                const frame = table.getBoundingClientRect();
                                return {scroll: table.scrollTop, offset: header.top - frame.top,
                                    width: document.documentElement.scrollWidth, viewport: window.innerWidth};
                            }
                            """);
                    assertTrue(((Number) geometry.get("scroll")).intValue() > 0
                            && Math.abs(((Number) geometry.get("offset")).doubleValue()) <= 2
                            && ((Number) geometry.get("width")).intValue() <= ((Number) geometry.get("viewport")).intValue(),
                            theme + " at " + viewport[0] + ": " + geometry);
                    page.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/browser-test-artifacts",
                            "process-list-" + viewport[0] + "-" + theme + ".png")));
                }
            }
            page.setViewportSize(1280, 800);
            // htmx wires the replacement controls during settling, after the new row count is visible.
            Locator settledRange = page.locator("#process-results:not(.htmx-settling) .result-range");
            page.locator("[data-page-size]").selectOption("25");
            assertThat(settledRange).hasText("Rows 1–25");
            page.locator("[data-page-action=next]").click();
            assertThat(settledRange).hasText("Rows 26–50");
            page.locator("[data-page-action=next]").click();
            assertThat(settledRange).hasText("Rows 51–51");
            assertThat(page.locator("[data-page-action=next]")).isDisabled();
            page.locator("[data-page-size]").selectOption("100");
            assertThat(settledRange).hasText("Rows 1–51");
        });
    }

    @Test
    void returnsToTheFilteredProcessList(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, admin, orderId) -> {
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
    void startsFromOneDashboardFormAndRefreshesTheCounters(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, admin, orderId) -> {
            var formGets = new AtomicInteger();
            var submissions = new AtomicInteger();
            page.onRequest(request -> {
                if (request.url().contains("/start-form")) formGets.incrementAndGet();
                if (request.method().equals("POST") && request.url().endsWith("/htmx/processes")) {
                    submissions.incrementAndGet();
                }
            });
            page.navigate(baseUrl + "/");
            var connection = page.locator("[data-refresh-message]");
            assertThat(connection).hasText("Live");
            var dialog = page.locator("#start-process-drawer");
            var key = dialog.locator("input[name=businessKey]");
            var variables = dialog.locator("textarea[name=variables]");
            page.locator("[data-start-type=ORDER]").click();
            key.fill("discarded");
            dialog.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Cancel")).click();
            page.locator("[data-start-type=SUPPORT_TICKET]").click();
            assertThat(dialog.locator("[name=type]")).hasValue("SUPPORT_TICKET");
            assertThat(key).hasValue("");
            assertThat(variables).hasValue("{}");
            key.fill("new-ticket");
            variables.fill("{bad}");
            dialog.locator("button[type=submit]").click();
            assertThat(dialog.locator("#start-status")).hasText("Invalid variables JSON object");
            assertThat(dialog).isVisible();
            assertThat(variables).hasValue("{bad}");
            assertThat(connection).hasText("Live");

            variables.fill("{}");
            var refresh = page.waitForResponse(response -> path(response).endsWith("/htmx/dashboard"),
                    () -> dialog.locator("button[type=submit]").click());
            assertEquals(200, refresh.status());
            assertThat(dialog).isHidden();
            assertEquals(0, formGets.get());
            assertEquals(2, submissions.get());
            assertEquals("SUPPORT_TICKET",
                    engine.processes().byBusinessKey("new-ticket").singleDetails().orElseThrow().type().name());

            var filter = page.locator("#definition-filter");
            filter.fill("ticket");
            var rows = page.locator("[data-definition-row]:visible");
            assertThat(rows).hasCount(1);
            page.waitForResponse(response -> path(response).endsWith("/htmx/dashboard"), () -> {});
            assertThat(rows).hasCount(1);
            filter.fill("missing type");
            assertThat(page.locator("[data-definition-empty]")).isVisible();
            filter.fill("");
            assertThat(rows).hasCount(2);
            page.locator("[data-diagram-type=SUPPORT_TICKET][data-diagram-open]").click();
            assertThat(page.locator("#diagram-dialog canvas").first()).isVisible();
        });
    }

    @Test
    void retriesAnInitialDashboardFailureAndAnUnavailableDetailsPoll(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, admin, orderId) -> {
            page.route("**/htmx/dashboard?*", route -> route.abort());
            page.navigate(baseUrl + "/");
            var status = page.locator("[data-refresh-message]");
            var retry = page.locator("[data-refresh-retry]");
            assertThat(status).hasText("Refresh failed");
            page.unroute("**/htmx/dashboard?*");
            retry.click();
            assertThat(status).hasText("Live");
            assertThat(page.locator("[data-refresh-age]")).containsText("Checked");
            assertThat(retry).isHidden();

            page.navigate(baseUrl + "/processes");
            openOrder(page, orderId);
            var endpoint = "**/htmx/processes/" + orderId + "/details?since=*";
            page.route(endpoint, route -> route.fulfill(new Route.FulfillOptions().setStatus(500)));
            assertThat(status).hasText("Refresh failed", new com.microsoft.playwright.assertions.LocatorAssertions.HasTextOptions()
                    .setTimeout(10000));
            assertThat(page.locator("#metadata-panel")).containsText(ORDER_KEY);
            page.unroute(endpoint);
            var recovered = page.waitForResponse(response -> path(response).endsWith("/details"), retry::click);
            assertEquals(204, recovered.status());
            assertThat(status).hasText("Live");
            // Resizing across the mobile breakpoint animates the sidebar width.
            page.emulateMedia(new Page.EmulateMediaOptions().setReducedMotion(ReducedMotion.REDUCE));
            for (int width : List.of(1920, 390)) {
                page.setViewportSize(width, 900);
                assertEquals(page.locator("#metadata-panel").boundingBox().x, status.boundingBox().x, 1.0);
            }

            page.route(endpoint, route -> route.fulfill(new Route.FulfillOptions().setStatus(404)));
            assertThat(status).hasText("Process is no longer available",
                    new com.microsoft.playwright.assertions.LocatorAssertions.HasTextOptions().setTimeout(10000));
        });
    }

    @Test
    void focusesTheCurrentNodeAndHighlightsHistoryWithoutMovingTheGraph(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, admin, orderId) -> {
            page.setDefaultTimeout(5000);
            page.navigate(baseUrl + "/processes");
            openOrder(page, orderId);
            waitForCurrentDiagramState(page, State.WAITING_FOR_PAYMENT);
            var focus = page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Focus current state"));
            var phase = focus.count() == 0 ? "before" : "after";
            captureDiagram(page, phase + "-order-details");
            var expected = State.WAITING_FOR_PAYMENT.name();
            page.locator("[data-diagram-control=zoom-out]").click();
            var before = diagramViewport(page);
            focus.press("Enter");
            var focused = diagramViewport(page);
            assertTrue(focused.zoom() >= Math.max(1, before.zoom()));
            assertTrue((boolean) page.locator("#diagram-canvas").evaluate("""
                    (canvas, state) => {
                        const node = canvas._cyreg.cy.getElementById(state);
                        const {x, y} = node.renderedPosition();
                        return Math.abs(x - canvas.clientWidth / 2) <= 1
                            && Math.abs(y - canvas.clientHeight / 2) <= 1;
                    }
                    """, expected));
            page.locator("label[for=tab-history]").click();
            var historyEntry = page.locator("[data-history-state=" + expected + "] .history-state");
            historyEntry.hover();
            assertHistoryHighlight(page, expected, true);
            page.locator("#metadata-panel").hover();
            assertHistoryHighlight(page, expected, false);
            historyEntry.focus();
            assertHistoryHighlight(page, expected, true);
            assertEquals(focused, diagramViewport(page));
            page.locator("label[for=tab-timers]").click();
            assertHistoryHighlight(page, expected, false);

            admin.moveProcessToState(orderId, State.MANUAL_REVIEW);
            waitForCurrentDiagramState(page, State.MANUAL_REVIEW);
            assertEquals(focused, diagramViewport(page));
            focus.press("Space");
            assertThat(focus).isEnabled();
            page.locator("[data-diagram-control=fit]").click();
            assertThat(focus).isEnabled();
            var expand = page.locator("[data-diagram-control=fullscreen]");
            expand.click();
            assertThat(page.locator(".diagram-canvas-shell:fullscreen")).isVisible();
            focus.press("Space");
            assertThat(focus).isEnabled();
            expand.click();
            assertThat(page.locator(".diagram-canvas-shell:fullscreen")).hasCount(0);
        });
    }

    @Test
    void capturesDefinitionDiagramsInBothThemes(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, admin, orderId) -> {
            page.navigate(baseUrl + "/processes");
            openOrder(page, orderId);
            waitForCurrentDiagramState(page, State.WAITING_FOR_PAYMENT);
            var phase = page.locator("[data-diagram-control=focus-current]").count() == 0 ? "before" : "after";
            page.navigate(baseUrl + "/");
            for (String type : List.of("ORDER", "SUPPORT_TICKET")) {
                page.locator("[data-diagram-open][data-diagram-type=" + type + "]").click();
                assertThat(page.locator("#diagram-dialog canvas").first()).isVisible();
                assertThat(page.locator("[data-diagram-control=focus-current]")).hasCount(0);
                captureDiagram(page, phase + "-" + type.toLowerCase(java.util.Locale.ROOT) + "-dashboard");
                page.locator("#diagram-dialog").press("Escape");
            }
        });
    }

    private static void assertHistoryHighlight(Page page, String state, boolean expected) {
        page.waitForFunction("""
                ([state, expected]) => document.getElementById('diagram-canvas')._cyreg.cy
                    .getElementById(state).hasClass('history-highlight') === expected
                """, List.of(state, expected)).dispose();
    }

    private static void captureDiagram(Page page, String name) {
        for (String theme : List.of("light", "dark")) {
            page.evaluate("theme => document.documentElement.dataset.theme = theme", theme);
            page.locator("#diagram-canvas").screenshot(new Locator.ScreenshotOptions().setPath(
                    Path.of("target/browser-test-artifacts", "diagram-" + name + "-" + theme + ".png")));
        }
    }

    @Test
    void preservesDetailsStateAcrossPollingRefresh(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, admin, orderId) -> {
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
            long initialRevision = admin.findProcessRevision(orderId).orElseThrow();
            Response refresh = page.waitForResponse(
                    response -> isPoll(response, detailsPath, initialRevision) && response.status() == 200,
                    () -> admin.moveProcessToState(orderId, State.MANUAL_REVIEW));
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
            long refreshedRevision = admin.findProcessRevision(orderId).orElseThrow();
            Response unchanged = page.waitForResponse(
                    response -> isPoll(response, detailsPath, refreshedRevision), () -> {});
            assertEquals(204, unchanged.status());
        });
    }

    @Test
    void keepsFailureDetailsOpenThroughRefreshAndClearsThemAfterRetry(TestInfo test) {
        withBrowser(test, "", "/ruslo", 28, (page, baseUrl, engine, admin, orderId) -> {
            page.navigate(baseUrl + "/");
            assertThat(page.locator("[data-definition-row]:visible")).hasCount(30);
            page.locator("#definition-filter").fill("diagnostic");
            assertThat(page.locator("[data-definition-row]:visible")).hasCount(1);

            var id = engine.newProcess(ProcessType.of("DIAGNOSTIC")).start();
            var failed = new ProcessEngineEmulator(engine).runUntilStop(id);
            assertEquals(ProcessStatus.FAILED, failed.status());
            page.navigate(baseUrl + "/processes/" + id);
            var failure = page.locator(".hero-error");
            assertThat(failure).containsText("Connection unavailable");
            var disclosure = failure.locator("[data-failure-details]");
            disclosure.locator("summary").click();
            assertThat(disclosure.locator("pre")).containsText("Retry detail");
            String endpoint = "/ruslo/htmx/processes/" + id + "/details";
            var unchanged = page.waitForResponse(response -> isPoll(response, endpoint, failed.revision()), () -> {});
            assertEquals(204, unchanged.status());
            assertThat(disclosure.locator("pre")).isVisible();
            var updated = page.waitForResponse(response -> isPoll(response, endpoint, failed.revision())
                            && response.status() == 200,
                    () -> admin.setProcessVariable(id, VariableType.of("shadow", String.class), "updated"));
            assertEquals(200, updated.status());
            assertThat(disclosure.locator("pre")).isVisible();

            page.locator(".actions-menu summary").click();
            page.locator(".actions-menu [hx-post$='/retry-current-step']").click();
            page.locator("[data-confirm-accept]").click();
            assertThat(failure).hasCount(0);
            assertThat(page.locator(".hero-title-row .badge")).hasText("ACTIVE");
        });
    }

    @Test
    void initializesModulesUnderAContextPathAndCustomAdminBase(TestInfo test) {
        withBrowser(test, "/app", "/operator", (page, baseUrl, engine, admin, orderId) -> {
            List<String> scriptErrors = new ArrayList<>();
            page.onPageError(scriptErrors::add);
            var firstRefresh = page.waitForResponse(response -> path(response).endsWith("/htmx/dashboard"),
                    () -> page.navigate(baseUrl + "/"));
            assertEquals(200, firstRefresh.status());
            assertTrue(URI.create(firstRefresh.url()).getQuery().startsWith("timeZone="));
            assertThat(page.locator("[data-refresh-message]")).hasText("Live");

            for (String filename : List.of("admin.js", "shell.js", "time.js", "processes.js", "process-details.js", "diagram.js")) {
                var asset = page.request().get(baseUrl + "/assets/" + filename);
                assertEquals(200, asset.status());
                assertTrue(asset.headers().get("content-type").contains("javascript"), filename);
            }

            page.navigate(baseUrl + "/processes");
            openOrder(page, orderId);
            waitForCurrentDiagramState(page, State.WAITING_FOR_PAYMENT);
            var dialog = page.locator("#add-variable-modal");
            var url = "**/htmx/processes/" + orderId + "/variables";
            page.route(url, route -> route.fulfill(new Route.FulfillOptions()
                    .setStatus(500)
                    .setHeaders(Map.of("HX-Trigger", "{\"toast\":{\"kind\":\"error\",\"text\":\"Action failed\"}}"))
                    .setBody("<div class='status-line error'>The action failed. Check the application log.</div>")));
            variableRow(page, "customer").locator("[data-variable-edit]").click();
            assertEquals(500, submitVariable(page, dialog, orderId).status());
            assertThat(dialog).isVisible();
            assertThat(dialog.locator("#add-variable-status")).hasText("The action failed. Check the application log.");
            assertThat(page.locator("[data-refresh-message]")).hasText("Live");
            assertEquals(List.of(), scriptErrors);
        });
    }

    @Test
    void preservesExactNumbersWhenEditingAnObject(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, admin, orderId) -> {
            var payload = new Payload(9007199254740993L, new BigDecimal("12.00"),
                    new BigDecimal("0.12345678901234567890123456789"), "before edit");
            Map<String, Object> initial = Map.of(
                    "id", payload.id(), "amount", payload.amount(), "fraction", payload.fraction(),
                    "note", payload.note());
            admin.setProcessVariable(orderId, VariableType.of("payload", Payload.class), payload);
            String originalJson = variableJson(engine, orderId, "payload");
            assertEquals(initial, EXACT_JSON.readValue(originalJson, Object.class));

            page.navigate(baseUrl + "/processes");
            openOrder(page, orderId);
            Locator row = variableRow(page, "payload");
            Locator summary = row.locator("summary");
            assertThat(summary).hasText(originalJson);
            summary.click();
            Locator expanded = row.locator("pre");
            assertThat(expanded).isVisible();
            assertTrue(expanded.textContent().contains("\n  "));
            assertEquals(initial, EXACT_JSON.readValue(expanded.textContent(), Object.class));

            // Capture the clipboard write without replacing the host clipboard.
            page.evaluate("""
                    () => Object.defineProperty(navigator, 'clipboard', {
                        value: {writeText: async text => { window.copiedVariable = text; }}
                    })
                    """);
            row.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Copy value")).click();
            assertThat(page.getByText("Copied to clipboard", new Page.GetByTextOptions().setExact(true))).isVisible();
            assertEquals(originalJson, page.evaluate("window.copiedVariable"));

            row.locator("[data-variable-edit]").click();
            Locator dialog = page.locator("#add-variable-modal");
            Locator value = dialog.locator("textarea[name=jsonValue]");
            assertThat(value).hasValue(originalJson);
            value.fill(value.inputValue().replace("before edit", "after edit"));
            assertEquals(200, submitVariable(page, dialog, orderId).status());
            assertThat(dialog).isHidden();

            var expected = new HashMap<>(initial);
            expected.put("note", "after edit");
            String savedJson = variableJson(engine, orderId, "payload");
            assertEquals(expected, EXACT_JSON.readValue(savedJson, Object.class));
        });
    }

    @Test
    void editsScalarsAndArraysAcrossPollingAndKeepsInvalidInput(TestInfo test) {
        withBrowser(test, (page, baseUrl, engine, admin, orderId) -> {
            long largeLong = 9007199254740993L;
            String quotedText = "She said \"<em>hello</em>\"";
            var largeInteger = new BigInteger("900719925474099300001");
            var decimal = new BigDecimal("0.0012300");
            Object[] items = {largeInteger, decimal, quotedText};
            admin.setProcessVariable(orderId, VariableType.of("largeLong", Long.class), largeLong);
            admin.setProcessVariable(orderId, VariableType.of("nothing", Object.class), null);
            admin.setProcessVariable(orderId, VariableType.of("quoted", String.class), quotedText);
            admin.setProcessVariable(orderId, VariableType.of("items", Object[].class), items);

            page.navigate(baseUrl + "/processes");
            openOrder(page, orderId);
            Locator dialog = page.locator("#add-variable-modal");
            Locator value = dialog.locator("textarea[name=jsonValue]");

            Map<String, String> scalars = Map.of("largeLong", Long.toString(largeLong), "nothing", "null",
                    "quoted", EXACT_JSON.writeValueAsString(quotedText));
            for (var entry : scalars.entrySet()) {
                var name = entry.getKey();
                var json = entry.getValue();
                Locator row = variableRow(page, name);
                assertThat(row.locator("details")).hasCount(0);
                assertThat(row.locator("pre")).hasText(json);
                assertThat(row.locator("pre em")).hasCount(0);
                row.locator("[data-variable-edit]").click();
                assertThat(value).hasValue(json);
                assertEquals(200, submitVariable(page, dialog, orderId).status());
                assertThat(dialog).isHidden();
                assertEquals(json, variableJson(engine, orderId, name));
            }

            Locator array = variableRow(page, "items");
            Locator preview = array.locator("pre");
            array.locator("summary").click();
            assertThat(preview).isVisible();
            assertTrue(preview.textContent().contains("\n  "));
            assertEquals(List.of(items), EXACT_JSON.readValue(preview.textContent(), Object.class));
            assertThat(preview.locator("em")).hasCount(0);

            array.locator("[data-variable-edit]").click();
            assertThat(value).hasValue(variableJson(engine, orderId, "items"));
            dialog.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Cancel")).click();
            assertThat(dialog).isHidden();

            String detailsEndpoint = "htmx/processes/" + orderId + "/details";
            long shownRevision = admin.findProcessRevision(orderId).orElseThrow();
            assertThat(page.locator(".details-poll"))
                .hasAttribute("hx-get", detailsEndpoint + "?since=" + shownRevision);
            items[2] = "after polling";
            Response refresh = page.waitForResponse(
                    response -> isPoll(response, "/ruslo/" + detailsEndpoint, shownRevision) && response.status() == 200,
                    () -> admin.setProcessVariable(orderId, VariableType.of("items", Object[].class), items));
            assertEquals(200, refresh.status());
            assertThat(preview).containsText("after polling");
            assertThat(preview).isVisible();
            assertEquals(List.of(items), EXACT_JSON.readValue(preview.textContent(), Object.class));

            String refreshedJson = variableJson(engine, orderId, "items");
            array.locator("[data-variable-edit]").click();
            assertThat(value).hasValue(refreshedJson);
            String invalid = "[\n  " + largeInteger + ",\n  broken\n]";
            value.fill(invalid);
            assertEquals(422, submitVariable(page, dialog, orderId).status());
            assertThat(dialog).isVisible();
            assertThat(dialog.locator("#add-variable-status")).hasText("Invalid JSON value");
            assertThat(value).hasValue(invalid);
            assertEquals(refreshedJson, variableJson(engine, orderId, "items"));

            value.fill(refreshedJson.replace("after polling", "after edit"));
            assertEquals(200, submitVariable(page, dialog, orderId).status());
            assertThat(dialog).isHidden();
            assertEquals(List.of(largeInteger, decimal, "after edit"),
                    EXACT_JSON.readValue(variableJson(engine, orderId, "items"), Object.class));
        });
    }

    private static Locator variableRow(Page page, String name) {
        return page.locator("[data-variable-name=" + name + "]");
    }

    private static Response submitVariable(Page page, Locator dialog, UUID orderId) {
        return page.waitForResponse(
                response -> response.request().method().equals("POST")
                        && path(response).endsWith("/" + orderId + "/variables"),
                () -> dialog.locator("button[type=submit]").click());
    }

    private static String variableJson(ProcessEngine engine, UUID orderId, String name) {
        return engine.processes().byId(orderId).singleDetails().orElseThrow().variables().asJsonMap().get(name);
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
        withBrowser(test, "", "/ruslo", scenario);
    }

    private static void withBrowser(TestInfo test, String contextPath, String adminPath, BrowserScenario scenario) {
        withBrowser(test, contextPath, adminPath, 0, scenario);
    }

    private static void withBrowser(TestInfo test, String contextPath, String adminPath, int additionalDefinitions,
            BrowserScenario scenario) {
        var builder = new SpringApplicationBuilder(BrowserApplication.class);
        if (additionalDefinitions > 0) {
            builder.initializers(context -> {
                var registrations = (GenericApplicationContext) context;
                registrations.registerBean("diagnosticDefinition", ProcessDefinition.class,
                        () -> spec -> spec.type("DIAGNOSTIC").description("Diagnostic test process")
                            .onError((step, error) -> ErrorResult.fail())
                            .initialState(ProcessState.of("CHECK"))
                            .step(ProcessState.of("CHECK"),
                                    step -> { throw new IllegalStateException("Connection unavailable\nRetry detail"); },
                                    ProcessState.of("DONE"))
                            .terminal(ProcessState.of("DONE"))
                            .build());
                for (int index = 1; index < additionalDefinitions; index++) {
                    var name = "EXTRA_DEFINITION_WITH_A_LONG_TYPE_NAME_" + index;
                    registrations.registerBean(name, ProcessDefinition.class,
                            () -> spec -> spec.type(name)
                                .initialState(ProcessState.of("CHECK"))
                                .step(ProcessState.of("CHECK"), step -> {}, ProcessState.of("DONE"))
                                .terminal(ProcessState.of("DONE"))
                                .build());
                }
            });
        }
        try (var app = builder.run(
                "--server.address=127.0.0.1",
                "--server.port=0",
                "--server.servlet.context-path=" + contextPath,
                "--ruslo.admin-ui.base-path=" + adminPath,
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
                    .variable(VariableType.of("customer", Object.class), Map.of("name", "Ada Lovelace"))
                    .start();
            admin.moveProcessToState(orderId, State.WAITING_FOR_PAYMENT);
            engine.newProcess(SupportTicketProcessDefinition.TYPE).businessKey(TICKET_KEY).start();
            int port = ((WebServerApplicationContext) app).getWebServer().getPort();

            Page page = context.newPage();
            context.tracing().start(new Tracing.StartOptions().setScreenshots(true).setSnapshots(true));
            try {
                scenario.run(page, "http://127.0.0.1:" + port + contextPath + adminPath, engine, admin, orderId);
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
        void run(Page page, String baseUrl, ProcessEngine engine, ProcessEngineAdmin admin, UUID orderId);
    }

    private record Viewport(double zoom, double x, double y) {}

    private record Payload(long id, BigDecimal amount, BigDecimal fraction, String note) {}

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({OrderProcessDefinition.class, SupportTicketProcessDefinition.class})
    static class BrowserApplication {}
}
