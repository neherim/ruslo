package io.github.neherim.ruslo.admin.dev;

import io.github.neherim.ruslo.admin.dev.process.OrderProcessDefinition;
import io.github.neherim.ruslo.admin.dev.process.SupportTicketProcessDefinition;
import io.github.neherim.ruslo.core.api.ProcessEngine;
import io.github.neherim.ruslo.core.api.definition.VariableType;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.util.Map;

/**
 * Application for local development of the admin UI.
 */
@SpringBootApplication
public class AdminUiDevApplication {
    public static void main(String[] args) {
        SpringApplication.run(AdminUiDevApplication.class, args);
    }

    /**
     * Starts demo processes after application startup.
     */
    @Bean
    public ApplicationRunner adminUiDevData(ProcessEngine processEngine) {
        return args -> {
            processEngine.newProcess(OrderProcessDefinition.TYPE)
                .businessKey("order-1001")
                .variable(VariableType.of("customer", Object.class), Map.of("name", "Ada Lovelace", "tier", "gold"))
                .variable(VariableType.of("amount", Integer.class), 12990)
                .start();

            processEngine.newProcess(OrderProcessDefinition.TYPE)
                .businessKey("order-1002")
                .variable(VariableType.of("customer", Object.class), Map.of("name", "Grace Hopper", "tier", "standard"))
                .variable(VariableType.of("reason", String.class), "Manual approval required")
                .variable(VariableType.of("error", Boolean.class), true)
                .start();

            processEngine.newProcess(SupportTicketProcessDefinition.TYPE)
                .businessKey("ticket-2001")
                .variable(VariableType.of("requester", Object.class), Map.of("name", "Katherine Johnson", "plan", "enterprise"))
                .variable(VariableType.of("priority", String.class), "high")
                .start();
        };
    }
}
