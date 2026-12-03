package br.edu.troca.controllers;

import br.edu.troca.dtos.Dtos.*;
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
public class CategoriaController {
  private final CategoriaService categories;

  public CategoriaController(CategoriaService categories) {
    this.categories = categories;
  }

  @Operation(
      summary = "Listar categorias",
      description =
          "Filtro nome sem distinguir caixa. page inicia em 0; size padrão 20, máximo 100. sort:"
              + " nome,asc|desc; desempate por ID.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/categorias")
  public Pagina<CategoriaSaida> listar(
      @RequestParam(required = false) String nome,
      @Parameter(description = "Página inicial 0; page * size deve ser <= 2147483647.",
          schema = @Schema(minimum = "0", defaultValue = "0"))
      @RequestParam(defaultValue = "0") int page,
      @Parameter(description = "Quantidade por página, entre 1 e 100.",
          schema = @Schema(minimum = "1", maximum = "100", defaultValue = "20"))
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String sort) {
    return categories.categorias(nome, Pages.of(page, size, sort, "nome,asc", "nome"));
  }

  @Operation(summary = "Consultar categoria", description = "Exige autenticação.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/categorias/{id}")
  public CategoriaSaida consultar(@PathVariable UUID id) {
    return categories.consultar(id);
  }

  @Operation(
      summary = "Criar categoria",
      description =
          "Qualquer autenticado. Nome obrigatório até 60 caracteres, único sem distinguir caixa e"
              + " espaços nas extremidades. Retorna Location.")
  @ApiResponse(responseCode = "201", description = "Criado",
      headers = @Header(name = "Location", description = "URI do recurso criado",
          schema = @Schema(type = "string", format = "uri")))
  @PostMapping("/categorias")
  public ResponseEntity<CategoriaSaida> criar(@Valid @RequestBody CategoriaEntrada in) {
    var c = categories.criar(in);
    return ResponseEntity.created(URI.create("/categorias/" + c.id())).body(c);
  }

  @Operation(
      summary = "Atualizar categoria",
      description =
          "Qualquer autenticado. Nome obrigatório até 60 caracteres, único sem distinguir caixa.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @PutMapping("/categorias/{id}")
  public CategoriaSaida atualizar(@PathVariable UUID id, @Valid @RequestBody CategoriaEntrada in) {
    return categories.atualizar(id, in);
  }

  @Operation(
      summary = "Excluir categoria",
      description = "Qualquer autenticado. Categoria referenciada por livro retorna 409.")
  @ApiResponse(responseCode = "204", description = "Sucesso", content = @Content)
  @DeleteMapping("/categorias/{id}")
  public ResponseEntity<Void> excluir(@PathVariable UUID id) {
    categories.excluir(id);
    return ResponseEntity.noContent().build();
  }
}
