package org.donornexa.backend.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class CnicValidator implements ConstraintValidator<ValidCnic, String> {

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        return InputPatterns.isValidCnicInput(value);
    }
}
