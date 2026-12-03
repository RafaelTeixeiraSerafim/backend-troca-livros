package br.edu.troca.dtos;

import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.util.List;

/** Schema do ProblemDetail emitido por ApiErrors e pelo filtro de autenticação. */
@Schema(description = "Erro HTTP em application/problem+json. errors aparece em falhas de validação de campos.")
public record ErroHttp(
    URI type,
    String title,
    int status,
    String detail,
    URI instance,
    @Schema(description = "Código estável da aplicação.", example = "ENTRADA_INVALIDA") String code,
    List<ErroCampo> errors) {
  public record ErroCampo(String field, String message) {}
}
