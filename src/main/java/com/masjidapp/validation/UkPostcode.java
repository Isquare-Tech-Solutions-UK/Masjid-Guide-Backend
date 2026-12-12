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

/** A UK postcode (see {@link UkFormats#isPostcode}); empty is allowed. */
@Documented
@Constraint(validatedBy = UkPostcode.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface UkPostcode {
    String message() default UkFormats.POSTCODE_MESSAGE;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<UkPostcode, String> {
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return UkFormats.isPostcode(value);
        }
    }
}
