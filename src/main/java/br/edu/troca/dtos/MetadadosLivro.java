package br.edu.troca.dtos;

import jakarta.validation.*;
import java.lang.annotation.*;

/** Valida os campos condicionais sem expor getters auxiliares no JSON ou no OpenAPI. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = MetadadosLivro.Validator.class)
public @interface MetadadosLivro {
  String message() default "obrigatório quando ISBN não é informado";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<MetadadosLivro, Dtos.LivroEntrada> {
    @Override
    public boolean isValid(Dtos.LivroEntrada value, ConstraintValidatorContext context) {
      if (value == null || preenchido(value.isbn())) return true;
      boolean valid = true;
      context.disableDefaultConstraintViolation();
      if (!preenchido(value.titulo())) {
        erro(context, "titulo");
        valid = false;
      }
      if (!preenchido(value.autor())) {
        erro(context, "autor");
        valid = false;
      }
      return valid;
    }

    private static boolean preenchido(String value) {
      return value != null && !value.isBlank();
    }

    private static void erro(ConstraintValidatorContext context, String field) {
      context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
          .addPropertyNode(field)
          .addConstraintViolation();
    }
  }
}
