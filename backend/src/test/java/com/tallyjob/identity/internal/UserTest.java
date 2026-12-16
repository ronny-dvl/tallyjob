package com.tallyjob.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

class UserTest {

    @Test
    void rejectsAnEmptyAuthenticationIdentity() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(new User(" ", null)))
                    .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString())
                            .isEqualTo("authSubject"));
        }
    }

    @Test
    void allowsAnUnknownDisplayNameWithoutInventingIdentityOrTimestamps() {
        User user = new User("synthetic-subject", null);

        assertThat(user.getDisplayName()).isNull();
        assertThat(user.getId()).isNull();
        assertThat(user.getCreatedAt()).isNull();
        assertThat(user.getUpdatedAt()).isNull();
        assertThat(user.isActive()).isTrue();
        assertThat(user.getLockVersion()).isZero();
    }
}
