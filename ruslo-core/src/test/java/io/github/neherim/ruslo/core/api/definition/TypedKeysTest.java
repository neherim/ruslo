package io.github.neherim.ruslo.core.api.definition;

import io.github.neherim.ruslo.core.api.ProcessStartBuilder;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TypedKeysTest {
    private record Items(List<String> values) {
    }

    @Test
    void factoriesRequireAnExplicitClass() {
        assertThrows(NoSuchMethodException.class, () -> MessageType.class.getMethod("of", String.class, Object[].class));
        assertThrows(NoSuchMethodException.class, () -> VariableType.class.getMethod("of", String.class, Object[].class));
        assertEquals(Items.class, MessageType.of("items", Items.class).clazz());
        assertEquals(Items.class, VariableType.of("items", Items.class).clazz());
    }

    @Test
    void startBuilderRequiresATypedVariable() {
        assertThrows(NoSuchMethodException.class,
                () -> ProcessStartBuilder.class.getMethod("variable", String.class, Object.class));
    }

    @Test
    void genericClassesFailFastWithRecordHint() {
        var messageFailure = assertThrows(IllegalArgumentException.class, () -> MessageType.of("items", List.class));
        assertTrue(messageFailure.getMessage().contains("record"));
        assertThrows(IllegalArgumentException.class, () -> VariableType.of("items", Map.class));
        assertThrows(IllegalArgumentException.class, () -> new MessageType<>("items", List.class));
        assertThrows(IllegalArgumentException.class, () -> new VariableType<>("items", Map.class));
    }

    @Test
    void namesAndClassesAreValidatedByConstructorsAndFactories() {
        for (String name : new String[]{null, "", " "}) {
            assertThrows(IllegalArgumentException.class, () -> MessageType.of(name, String.class));
            assertThrows(IllegalArgumentException.class, () -> VariableType.of(name, String.class));
            assertThrows(IllegalArgumentException.class, () -> new VariableType<>(name, String.class));
        }
        assertThrows(NullPointerException.class, () -> MessageType.of("key", null));
        assertThrows(NullPointerException.class, () -> VariableType.of("key", null));
    }
}
