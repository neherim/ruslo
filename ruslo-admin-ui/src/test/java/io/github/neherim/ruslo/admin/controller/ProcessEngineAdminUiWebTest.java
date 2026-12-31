package io.github.neherim.ruslo.admin.controller;

import io.github.neherim.ruslo.admin.dev.process.OrderProcessDefinition;
import io.github.neherim.ruslo.admin.dto.ProcessPageResponse;
import io.github.neherim.ruslo.admin.dto.ProcessSummaryResponse;
import io.github.neherim.ruslo.core.api.ProcessEngine;
import io.github.neherim.ruslo.core.api.ProcessEngineAdmin;
import io.github.neherim.ruslo.core.api.definition.VariableType;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Checks the admin UI in a servlet application context: assets, context path, response codes and search parameters.
 */
@SpringBootTest(
        classes = ProcessEngineAdminUiWebTest.TestApplication.class,
        properties = {
                "ruslo.dispatcher.enabled=false",
                "ruslo.admin-ui.enabled=true",
                "spring.datasource.url=jdbc:h2:mem:admin-ui-web-test;DB_CLOSE_DELAY=-1"
        }
)
class ProcessEngineAdminUiWebTest {
    private static final ZoneId BROWSER_ZONE = ZoneId.of("Pacific/Kiritimati");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ProcessEngine processEngine;

    @Autowired
    private ProcessEngineAdmin admin;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void searchRejectsInvalidInputAndReturnsOnlyTheRequestedFragment() throws Exception {
        var url = "/ruslo/processes";
        var invalid = mockMvc.perform(get(url).param("processId", "abc")
                .header("HX-Request", "true").header("HX-Target", "process-results"))
            .andExpect(status().isUnprocessableContent())
            .andExpect(header().string("HX-Push-Url", "false"))
            .andReturn().getResponse();
        assertThat(Jsoup.parse(invalid.getContentAsString()).body().children().eachAttr("id"))
            .containsExactly("process-results");
        assertThat(invalid.getContentAsString()).contains("Enter a valid UUID").doesNotContain("typeMismatch");

        mockMvc.perform(get(url).param("timeZone", "Invalid/Zone").param("nextRunAtTo", "yesterday"))
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("Enter a valid time zone")));

        var full = mockMvc.perform(get(url).param("processId", UUID.randomUUID().toString()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var fragment = mockMvc.perform(get(url).param("processId", UUID.randomUUID().toString())
                .header("HX-Request", "true").header("HX-Target", "process-results"))
            .andExpect(status().isOk())
            .andExpect(header().stringValues(HttpHeaders.VARY, "HX-Request", "HX-Target", "HX-History-Restore-Request"))
            .andReturn().getResponse().getContentAsByteArray();
        assertThat(fragment.length).isLessThan(full.length);
        mockMvc.perform(get(url).header("HX-Request", "true").header("HX-Target", "process-results")
                .header("HX-History-Restore-Request", "true"))
            .andExpect(content().string(containsString("id=\"filters\"")));
        mockMvc.perform(get(url).header("HX-Request", "true").header("HX-Target", "other"))
            .andExpect(content().string(containsString("id=\"filters\"")));
    }

    @Test
    void shouldServeAssetsUnderBasePathWithRevalidation() throws Exception {
        mockMvc.perform(get("/ruslo/assets/admin.js"))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"));
        mockMvc.perform(get("/ruslo/assets/diagram.js")).andExpect(status().isOk());
        mockMvc.perform(get("/ruslo/assets/vendor/cytoscape/3.34.3/cytoscape.min.js"))
            .andExpect(status().isOk());
    }

    @Test
    void shouldResolvePageLinksAgainstContextPath() throws Exception {
        mockMvc.perform(get("/app/ruslo/processes").contextPath("/app"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("<base href=\"/app/ruslo/\">")))
            .andExpect(content().string(containsString("href=\"assets/admin.css\"")))
            .andExpect(content().string(containsString("src=\"assets/admin.js\"")));
        var list = mockMvc.perform(get("/ruslo/processes")).andReturn().getResponse().getContentAsString();
        var dashboard = mockMvc.perform(get("/ruslo")).andReturn().getResponse().getContentAsString();
        assertThat(Jsoup.parse(list).select("script[src='assets/diagram.js']")).isEmpty();
        assertThat(Jsoup.parse(dashboard).select("script[type=module][src='assets/diagram.js']")).hasSize(1);
    }

    @Test
    void shouldReturnNotFoundForUnknownProcess() throws Exception {
        mockMvc.perform(get("/ruslo/processes/{id}", UUID.randomUUID()))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/ruslo/htmx/processes/{id}/details", UUID.randomUUID()))
            .andExpect(status().isNotFound());
    }

    @Test
    void shouldRenderVariablesOnInitialDetailsPageAndSaveChangesThroughItsForm() throws Exception {
        var name = "customer";
        var processId = processEngine.newProcess(OrderProcessDefinition.TYPE)
            .variable(VariableType.of(name, String.class), "Ada")
            .start();

        var response = mockMvc.perform(get("/ruslo/processes/{id}", processId))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse();
        var page = Jsoup.parse(response.getContentAsString());

        assertThat(page.select("[hx-trigger]")).noneMatch(element ->
                element.attr("hx-trigger").matches("(?s)(?:.*,)?\\s*load\\b.*"));
        assertThat(page.select("button[data-variable-add]")).hasSize(1);
        assertThat(page.select("tr[data-variable-name=customer]:has(button[data-variable-edit])"))
            .singleElement()
            .satisfies(row -> assertThat(row.attr("data-variable-value")).isEqualTo("\"Ada\""));

        var form = page.expectFirst("dialog form:has(textarea[name=jsonValue])");
        assertThat(form.select("input[name=name]")).hasSize(1);
        assertThat(form.select("button[type=submit]")).hasSize(1);
        assertThat(form.attr("hx-post")).isEqualTo("htmx/processes/" + processId + "/variables");

        mockMvc.perform(post("/ruslo/" + form.attr("hx-post"))
            .param("name", name)
            .param("jsonValue", "\"Grace\""))
            .andExpect(status().isOk());

        assertThat(processEngine.processes().byId(processId).singleDetails().orElseThrow().variables().asJsonMap())
            .containsEntry(name, "\"Grace\"");
    }

    @Test
    void shouldRenderIndentedVariablesAsEscapedTextInTheServerResponse() throws Exception {
        var items = new Object[]{9007199254740993L, new BigDecimal("12.00"), "<em>hello</em>"};
        var processId = processEngine.newProcess(OrderProcessDefinition.TYPE)
            .variable(VariableType.of("items", Object[].class), items)
            .start();

        var response = mockMvc.perform(get("/ruslo/processes/{id}", processId))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse();
        var row = Jsoup.parse(response.getContentAsString()).expectFirst("[data-variable-name=items]");
        var original = "[9007199254740993,12.00,\"<em>hello</em>\"]";
        assertThat(row.attr("data-variable-value")).isEqualTo(original);
        assertThat(row.expectFirst("summary").text()).isEqualTo(original);
        assertThat(row.expectFirst("[data-copy]").attr("data-copy")).isEqualTo(original);
        assertThat(row.expectFirst("pre").wholeText())
            .isEqualTo("[\n  9007199254740993,\n  12.00,\n  \"<em>hello</em>\"\n]");
        assertThat(row.select("em")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "", "  \n"})
    void shouldStartProcessWithoutVariables(String variables) throws Exception {
        var businessKey = UUID.randomUUID().toString();

        mockMvc.perform(post("/ruslo/htmx/processes")
            .param("type", OrderProcessDefinition.TYPE.name())
            .param("businessKey", businessKey)
            .param("variables", variables))
            .andExpect(status().isOk());

        assertThat(processEngine.processes().byBusinessKey(businessKey).singleDetails().orElseThrow()
            .variables().asJsonMap()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "{bad"})
    void shouldRejectInvalidStartVariables(String variables) throws Exception {
        var businessKey = UUID.randomUUID().toString();

        mockMvc.perform(post("/ruslo/htmx/processes")
            .param("type", OrderProcessDefinition.TYPE.name())
            .param("businessKey", businessKey)
            .param("variables", variables))
            .andExpect(status().isUnprocessableContent())
            .andExpect(content().string(containsString("error\">Invalid variables JSON object</div>")));

        assertThat(processEngine.processes().byBusinessKey(businessKey).single()).isEmpty();
    }

    @Test
    void shouldRefreshDashboardAfterStartingAndDetailsAfterChangingState() throws Exception {
        var businessKey = UUID.randomUUID().toString();
        mockMvc.perform(post("/ruslo/htmx/processes").param("type", "ORDER").param("businessKey", businessKey))
            .andExpect(status().isOk())
            .andExpect(header().string("HX-Trigger", containsString("processListChanged")))
            .andExpect(content().string(containsString("Started ")));

        var process = processEngine.processes().byBusinessKey(businessKey).single().orElseThrow();
        mockMvc.perform(post("/ruslo/htmx/processes/{id}/state", process.id()).param("state", "MANUAL_REVIEW"))
            .andExpect(status().isOk())
            .andExpect(header().string("HX-Trigger", containsString("processDetailsChanged")))
            .andExpect(content().string(containsString("State changed")));
        assertThat(processEngine.processes().byId(process.id()).single().orElseThrow().state().name())
            .isEqualTo("MANUAL_REVIEW");
    }

    @Test
    void shouldPreserveDecimalScaleWhenStartingAndSettingVariables() throws Exception {
        var businessKey = UUID.randomUUID().toString();
        mockMvc.perform(post("/ruslo/htmx/processes")
            .param("type", OrderProcessDefinition.TYPE.name())
            .param("businessKey", businessKey)
            .param("variables", "{\"amount\":12.00,\"customer\":{\"items\":[1,null]},\"nothing\":null}"))
            .andExpect(status().isOk());

        var process = processEngine.processes().byBusinessKey(businessKey).singleDetails().orElseThrow();
        assertThat(process.variables().asJsonMap())
            .containsEntry("amount", "12.00")
            .containsEntry("customer", "{\"items\":[1,null]}")
            .containsEntry("nothing", "null");

        mockMvc.perform(post("/ruslo/htmx/processes/{id}/variables", process.id())
            .param("name", "extra")
            .param("jsonValue", "[0.0012300,null]"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/ruslo/htmx/processes/{id}/variables", process.id())
            .param("name", "addedNull")
            .param("jsonValue", "null"))
            .andExpect(status().isOk());

        assertThat(processEngine.processes().byId(process.id()).singleDetails().orElseThrow().variables().asJsonMap())
            .containsEntry("extra", "[0.0012300,null]")
            .containsEntry("addedNull", "null");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{bad", "", "  \n"})
    void shouldReturnUnprocessableStatusLineForInvalidVariableValue(String jsonValue) throws Exception {
        var processId = processEngine.newProcess(OrderProcessDefinition.TYPE).start();

        mockMvc.perform(post("/ruslo/htmx/processes/{id}/variables", processId)
            .param("name", "customer")
            .param("jsonValue", jsonValue))
            .andExpect(status().isUnprocessableContent())
            .andExpect(content().string(containsString("error\">Invalid JSON value</div>")))
            .andExpect(header().string("HX-Trigger", containsString("\"kind\":\"error\"")));
    }

    @Test
    void shouldParseMessageValueAsJson() throws Exception {
        var processId = processEngine.newProcess(OrderProcessDefinition.TYPE).start();
        admin.moveProcessToState(processId, OrderProcessDefinition.State.MANUAL_REVIEW);

        mockMvc.perform(post("/ruslo/htmx/processes/{id}/messages", processId)
            .param("name", "approveReview")
            .param("jsonValue", "unquoted"))
            .andExpect(status().isUnprocessableContent())
            .andExpect(content().string(containsString("error\">Invalid JSON value</div>")));
        mockMvc.perform(post("/ruslo/htmx/processes/{id}/messages", processId)
            .param("name", "approveReview")
            .param("jsonValue", "\"Approved\""))
            .andExpect(status().isOk())
            .andExpect(header().string("HX-Trigger", containsString("processDetailsChanged")));
    }

    @Test
    void pollingShouldRefreshAfterVariableChangesEvenWhenValuesHaveEqualHashes() throws Exception {
        var id = processEngine.newProcess(OrderProcessDefinition.TYPE)
            .variable(VariableType.of("customer", String.class), "Aa")
            .start();
        var html = mockMvc.perform(get("/ruslo/processes/{id}", id)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        var pollUrl = "/ruslo/" + Jsoup.parse(html).expectFirst(".details-poll").attr("hx-get");
        mockMvc.perform(get(pollUrl)).andExpect(status().isNoContent());

        mockMvc.perform(post("/ruslo/htmx/processes/{id}/variables", id)
            .param("name", "customer").param("jsonValue", "\"BB\"")).andExpect(status().isOk());

        var refreshed = mockMvc.perform(get(pollUrl)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        var fragment = Jsoup.parse(refreshed);
        assertThat(fragment.expectFirst("[data-variable-name=customer]").attr("data-variable-value"))
            .isEqualTo("\"BB\"");
        assertThat("/ruslo/" + fragment.expectFirst(".details-poll").attr("hx-get")).isNotEqualTo(pollUrl);
    }

    @Test
    void shouldRemoveVariableWithReservedCharactersInName() throws Exception {
        var name = "a/b?c#d%e";
        var processId = processEngine.newProcess(OrderProcessDefinition.TYPE)
            .variable(VariableType.of(name, Integer.class), 1)
            .start();

        var html = mockMvc.perform(get("/ruslo/processes/{id}", processId))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
        assertThat(html).contains("hx-delete=\"htmx/processes/" + processId + "/variables?name=a/b?c%23d%25e\"");

        mockMvc.perform(delete("/ruslo/htmx/processes/{id}/variables", processId).param("name", name))
            .andExpect(status().isOk());

        assertThat(processEngine.processes().byId(processId).singleDetails().orElseThrow().variables().asJsonMap())
            .doesNotContainKey(name);
    }

    @Test
    void shouldKeepPageSizeAndOffsetWithinBounds() throws Exception {
        var page = (ProcessPageResponse) mockMvc.perform(get("/ruslo/processes")
            .param("limit", "1000000")
            .param("offset", "-5"))
            .andExpect(status().isOk())
            .andReturn()
            .getModelAndView()
            .getModel()
            .get("page");

        assertThat(page.limit()).isEqualTo(100);
        assertThat(page.offset()).isEqualTo(0);
    }

    @Test
    void shouldReadDateFiltersInBrowserTimeZone() throws Exception {
        var processId = processEngine.newProcess(OrderProcessDefinition.TYPE).start();
        var browserNow = LocalDateTime.now(BROWSER_ZONE).truncatedTo(ChronoUnit.MINUTES);

        assertThat(searchCreatedFrom(browserNow.minusMinutes(5))).contains(processId);
        assertThat(searchCreatedFrom(browserNow.plusMinutes(5))).doesNotContain(processId);
    }

    @SuppressWarnings("unchecked")
    private List<UUID> searchCreatedFrom(LocalDateTime createdFrom) throws Exception {
        var processes = (List<ProcessSummaryResponse>) mockMvc.perform(get("/ruslo/processes")
            .param("createdAtFrom", createdFrom.toString())
            .param("timeZone", BROWSER_ZONE.getId()))
            .andExpect(status().isOk())
            .andReturn()
            .getModelAndView()
            .getModel()
            .get("processes");
        return processes.stream().map(ProcessSummaryResponse::id).toList();
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(OrderProcessDefinition.class)
    static class TestApplication {
    }
}
