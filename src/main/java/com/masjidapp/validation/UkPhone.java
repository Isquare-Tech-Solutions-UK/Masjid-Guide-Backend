package com.masjidapp.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** A UK phone number (see {@link UkFormats#isPhone}); empty is allowed. */
@Documented
@Constraint(validatedBy = UkPhone.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface UkPhone {
    String message() default UkFormats.PHONE_MESSAGE;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<UkPhone, String> {
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return UkFormats.isPhone(value);
        }
    }
}
