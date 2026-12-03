package br.edu.troca.controllers;

import br.edu.troca.dtos.Dtos.*;
import br.edu.troca.models.Condicao;
import br.edu.troca.services.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@ApiResponses({
  @ApiResponse(
      responseCode = "400",
      description = "Entrada ou paginação inválida",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = br.edu.troca.dtos.ErroHttp.class))),
  @ApiResponse(
      responseCode = "401",
      description = "Credencial ausente, inválida, expirada ou conta excluída",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = br.edu.troca.dtos.ErroHttp.class))),
  @ApiResponse(
      responseCode = "403",
      description = "Operação não permitida ao autenticado",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = br.edu.troca.dtos.ErroHttp.class))),
  @ApiResponse(
      responseCode = "404",
      description = "Recurso inexistente ou excluído",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = br.edu.troca.dtos.ErroHttp.class))),
  @ApiResponse(
      responseCode = "409",
      description = "Duplicidade, vínculo histórico, estado ou conflito concorrente",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = br.edu.troca.dtos.ErroHttp.class))),
  @ApiResponse(
      responseCode = "500",
      description = "Erro interno no servidor",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = br.edu.troca.dtos.ErroHttp.class)))
})
@RestController
public class LivroController {
  private final LivroService books;
  private final IsbnService isbnService;

  public LivroController(LivroService i, IsbnService isbn) {
    books = i;
    isbnService = isbn;
  }

  @Operation(
      summary = "Consultar metadados por ISBN",
      description =
          "Consulta Open Library com timeout configurável. Pares completos válidos retornam"
              + " OPEN_LIBRARY e fallback=false. Em resposta parcial ou falha, completa campos"
              + " ausentes com cache (CACHE, fallback=true); sem cache, preserva campos válidos"
              + " disponíveis (FALLBACK, fallback=true). ISBN inválido retorna 400.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/livros/isbn/{isbn}")
  public IsbnConsultaSaida consultarPorIsbn(@PathVariable String isbn) {
    return isbnService.consultar(isbn);
  }

  @Operation(
      summary = "Cadastrar livro",
      description =
          "Dono vem do JWT. Categoria deve existir. ISBN pode completar título/autor ausentes via"
              + " Open Library ou cache. Campos manuais têm prioridade. Se ainda faltar título ou"
              + " autor, retorna 400 DADOS_LIVRO_INCOMPLETOS. Retorna 201 e Location.")
  @ApiResponse(responseCode = "201", description = "Criado",
      headers = @Header(name = "Location", description = "URI do recurso criado",
          schema = @Schema(type = "string", format = "uri")))
  @PostMapping("/livros")
  public ResponseEntity<LivroSaida> criar(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody LivroEntrada in) {
    var i = books.criar(UUID.fromString(jwt.getSubject()), in);
    return ResponseEntity.created(URI.create("/livros/" + i.id())).body(i);
  }

  @Operation(summary = "Consultar livro", description = "Qualquer autenticado.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/livros/{id}")
  public LivroSaida consultar(@PathVariable UUID id) {
    return books.consultar(id);
  }

  @Operation(
      summary = "Atualizar livro",
      description =
          "Somente o dono; livro reservado retorna 409. ISBN completa título/autor ausentes,"
              + " preservando campos manuais; dados ainda incompletos retornam 400"
              + " DADOS_LIVRO_INCOMPLETOS.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @PutMapping("/livros/{id}")
  public LivroSaida atualizar(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @Valid @RequestBody LivroEntrada in) {
    return books.atualizar(UUID.fromString(jwt.getSubject()), id, in);
  }

  @Operation(
      summary = "Excluir livro",
      description =
          "Somente o dono; qualquer histórico de propostas impede exclusão e retorna 409.")
  @ApiResponse(responseCode = "204", description = "Sucesso", content = @Content)
  @DeleteMapping("/livros/{id}")
  public ResponseEntity<Void> excluir(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    books.excluir(UUID.fromString(jwt.getSubject()), id);
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Listar livros",
      description =
          "Combina categoriaId, condicao, disponivel, donoId e titulo. page inicia em 0; size"
              + " padrão 20, máximo 100. sort: titulo ou criadoEm; desempate por ID.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/livros")
  public Pagina<LivroSaida> listar(
      @RequestParam(required = false) UUID categoriaId,
      @RequestParam(required = false) Condicao condicao,
      @RequestParam(required = false) Boolean disponivel,
      @RequestParam(required = false) UUID donoId,
      @RequestParam(required = false) String titulo,
      @Parameter(description = "Página inicial 0; page * size deve ser <= 2147483647.",
          schema = @Schema(minimum = "0", defaultValue = "0"))
      @RequestParam(defaultValue = "0") int page,
      @Parameter(description = "Quantidade por página, entre 1 e 100.",
          schema = @Schema(minimum = "1", maximum = "100", defaultValue = "20"))
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String sort) {
    return books.listar(
        categoriaId,
        condicao,
        disponivel,
        donoId,
        titulo,
        Pages.of(page, size, sort, "criadoEm,desc", "criadoEm", "titulo"));
  }
}
