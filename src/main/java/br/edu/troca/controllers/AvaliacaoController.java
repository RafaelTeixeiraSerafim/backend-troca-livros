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
public class AvaliacaoController {
  private final AvaliacaoService reviews;

  public AvaliacaoController(AvaliacaoService r) {
    reviews = r;
  }

  @Operation(
      summary = "Avaliar troca concluída",
      description =
          "Somente participantes; uma avaliação por proposta e avaliador, mesmo após exclusão"
              + " lógica. Retorna 201 e Location /avaliacoes/{id}.")
  @ApiResponse(responseCode = "201", description = "Criado",
      headers = @Header(name = "Location", description = "URI do recurso criado",
          schema = @Schema(type = "string", format = "uri")))
  @PostMapping("/propostas/{id}/avaliacoes")
  public ResponseEntity<AvaliacaoSaida> avaliar(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @Valid @RequestBody AvaliacaoEntrada in) {
    var a = reviews.avaliar(UUID.fromString(jwt.getSubject()), id, in);
    return ResponseEntity.created(URI.create("/avaliacoes/" + a.id())).body(a);
  }

  @Operation(
      summary = "Listar avaliações",
      description =
          "Qualquer autenticado; excluídas omitidas. Filtros combinados propostaId e avaliadoId."
              + " page 0, size 20 até 100; sort nota ou criadoEm com desempate por ID.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/avaliacoes")
  public Pagina<AvaliacaoSaida> listar(
      @RequestParam(required = false) UUID propostaId,
      @RequestParam(required = false) UUID avaliadoId,
      @Parameter(description = "Página inicial 0; page * size deve ser <= 2147483647.",
          schema = @Schema(minimum = "0", defaultValue = "0"))
      @RequestParam(defaultValue = "0") int page,
      @Parameter(description = "Quantidade por página, entre 1 e 100.",
          schema = @Schema(minimum = "1", maximum = "100", defaultValue = "20"))
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String sort) {
    return reviews.listar(
        propostaId, avaliadoId, Pages.of(page, size, sort, "criadoEm,desc", "criadoEm", "nota"));
  }

  @Operation(
      summary = "Consultar avaliação",
      description = "Qualquer autenticado. Excluída retorna 404.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/avaliacoes/{id}")
  public AvaliacaoSaida consultar(@PathVariable UUID id) {
    return reviews.consultar(id);
  }

  @Operation(
      summary = "Atualizar avaliação",
      description =
          "Somente avaliador. Substitui nota e comentário; proposta, avaliador e avaliado"
              + " permanecem fixos.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @PutMapping("/avaliacoes/{id}")
  public AvaliacaoSaida atualizar(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @Valid @RequestBody AvaliacaoAtualizacao in) {
    return reviews.atualizar(UUID.fromString(jwt.getSubject()), id, in);
  }

  @Operation(
      summary = "Excluir avaliação",
      description =
          "Somente avaliador. Exclusão lógica remove das consultas, média e contagem; preserva"
              + " unicidade proposta/avaliador.")
  @ApiResponse(responseCode = "204", description = "Sucesso", content = @Content)
  @DeleteMapping("/avaliacoes/{id}")
  public ResponseEntity<Void> excluir(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    reviews.excluir(UUID.fromString(jwt.getSubject()), id);
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Consultar avaliações recebidas e agregados",
      description =
          "Qualquer autenticado. Página de avaliações ativas; média e quantidade de todas as ativas"
              + " do usuário, independentes da página. page 0, size 20 até 100; sort nota ou"
              + " criadoEm com desempate por ID.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/usuarios/{id}/avaliacoes")
  public AvaliacoesRecebidas recebidas(
      @PathVariable UUID id,
      @Parameter(description = "Página inicial 0; page * size deve ser <= 2147483647.",
          schema = @Schema(minimum = "0", defaultValue = "0"))
      @RequestParam(defaultValue = "0") int page,
      @Parameter(description = "Quantidade por página, entre 1 e 100.",
          schema = @Schema(minimum = "1", maximum = "100", defaultValue = "20"))
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String sort) {
    return reviews.recebidas(id, Pages.of(page, size, sort, "criadoEm,desc", "criadoEm", "nota"));
  }
}
