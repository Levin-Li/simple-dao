package com.levin.commons.dao.codegen;

import com.levin.commons.dao.domain.*;
import jakarta.persistence.Column;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PublicPersonalEntitiesTest {
    abstract static class Supported implements PersonalObject, OrganizedPublicObject, MultiTenantPublicObject {
        @Column String ownerId;
    }
    abstract static class Shared extends Supported implements OrganizedSharedObject {}
    abstract static class Required extends Supported { @Column(nullable=false) String ownerId; }

    @Test void onlyExplicitNullablePublicEntitiesCanOptIn() {
        var name = Supported.class.getName();
        assertFalse(PublicPersonalEntities.enabled(Supported.class, null));
        assertFalse(PublicPersonalEntities.enabled(Shared.class, name));
        assertTrue(PublicPersonalEntities.enabled(Supported.class, name));
        PublicPersonalEntities.validate(List.of(Supported.class), name);
        assertThrows(IllegalArgumentException.class, () -> PublicPersonalEntities.validate(List.of(Supported.class), "unknown"));
        for (Class<?> type : List.of(String.class, Shared.class, Required.class)) {
            assertThrows(IllegalArgumentException.class, () -> PublicPersonalEntities.validate(List.of(type), type.getName()));
        }
    }
}
