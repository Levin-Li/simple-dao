package com.levin.commons.dao.support;

import org.junit.jupiter.api.Test;

import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

/** 6.0 接入层依赖的 JDK 25 正式 API，编译和运行均不启用预览特性。 */
class ScopedValueBaselineTest {
    private static final ScopedValue<String> TENANT = ScopedValue.newInstance();

    @Test
    void nestedFailureRestoresOuterIdentityAndPoolRequiresExplicitBinding() throws Exception {
        try (var pool = Executors.newSingleThreadExecutor()) {
            ScopedValue.where(TENANT, "T1").call(() -> {
                assertThrows(IllegalStateException.class, () ->
                        ScopedValue.where(TENANT, "T2").run(() -> {
                            assertEquals("T2", TENANT.get());
                            throw new IllegalStateException();
                        }));
                assertEquals("T1", TENANT.get());
                assertFalse(pool.submit(TENANT::isBound).get());
                String identity = TENANT.get();
                assertEquals("T1", pool.submit(() ->
                        ScopedValue.where(TENANT, identity).call(TENANT::get)).get());
                assertFalse(pool.submit(TENANT::isBound).get());
                return null;
            });
            assertFalse(TENANT.isBound());
        }
    }
}
