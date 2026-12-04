package com.coolxer.component;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MenuSchemaInitializerTest {

    @Test
    void recognizesConstraintThatAlreadyAllowsFunctionType() {
        assertThat(MenuSchemaInitializer.allowsType("(`type` between 0 and 6)", 6)).isTrue();
        assertThat(MenuSchemaInitializer.allowsType("(`type` between 0 and 9)", 6)).isTrue();
    }

    @Test
    void rejectsConstraintThatDoesNotAllowFunctionType() {
        assertThat(MenuSchemaInitializer.allowsType("(`type` between 0 and 5)", 6)).isFalse();
        assertThat(MenuSchemaInitializer.allowsType(null, 6)).isFalse();
        assertThat(MenuSchemaInitializer.allowsType("(`type` in (0,1,2))", 6)).isFalse();
    }
}
