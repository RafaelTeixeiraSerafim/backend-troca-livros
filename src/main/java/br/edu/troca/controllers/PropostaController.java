package br.edu.troca.controllers;

import br.edu.troca.dtos.Dtos.*;
import br.edu.troca.models.Status;
import br.edu.troca.services.*;
import io.swagger.v3.oas.annotations.Operation;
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
              schema = @Schema(implementation = org.springframework.http.ProblemDetail.class))),
  @ApiResponse(
      responseCode = "401",
      description = "Credencial ausente, inválida, expirada ou conta excluída",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = org.springframework.http.ProblemDetail.class))),
  @ApiResponse(
      responseCode = "403",
      description = "Operação não permitida ao autenticado",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = org.springframework.http.ProblemDetail.class))),
  @ApiResponse(
      responseCode = "404",
      description = "Recurso inexistente ou excluído",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = org.springframework.http.ProblemDetail.class))),
  @ApiResponse(
      responseCode = "409",
      description = "Duplicidade, vínculo histórico, estado ou conflito concorrente",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = org.springframework.http.ProblemDetail.class))),
  @ApiResponse(
      responseCode = "500",
      description = "Erro interno no servidor",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = org.springframework.http.ProblemDetail.class)))
})
@RestController
public class PropostaController {
  private final PropostaService proposals;

  public PropostaController(PropostaService p) {
    proposals = p;
  }

  private UUID user(Jwt jwt) {
    return UUID.fromString(jwt.getSubject());
  }

  @Operation(
      summary = "Criar proposta",
      description =
          "Participantes distintos e livros disponíveis dos respectivos donos; ao menos um por"
              + " lado, sem duplicidade. PropostaLivro é composição sem CRUD próprio. Retorna 201 e"
              + " Location.")
  @ApiResponse(responseCode = "201", description = "Sucesso")
  @PostMapping("/propostas")
  public ResponseEntity<PropostaSaida> criar(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PropostaEntrada in) {
    var p = proposals.criar(user(jwt), in);
    return ResponseEntity.created(URI.create("/propostas/" + p.id())).body(p);
  }

  @Operation(
      summary = "Consultar proposta e seus livros",
      description = "Somente participantes. Proposta excluída retorna 404.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/propostas/{id}")
  public PropostaSaida consultar(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return proposals.consultar(user(jwt), id);
  }

  @Operation(
      summary = "Substituir proposta pendente",
      description =
          "Somente proponente. Substitui mensagem e composição dos livros atomicamente, revalidando"
              + " ambos os lados, propriedade, disponibilidade e duplicidades. Destinatário fixo.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @PutMapping("/propostas/{id}")
  public PropostaSaida atualizar(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @Valid @RequestBody PropostaAtualizacao in) {
    return proposals.atualizar(user(jwt), id, in);
  }

  @Operation(
      summary = "Excluir proposta pendente",
      description =
          "Somente proponente. Marca CANCELADA e excluida; preserva associações e histórico."
              + " Consultas e mutações posteriores retornam 404.")
  @ApiResponse(responseCode = "204", description = "Sucesso", content = @Content)
  @DeleteMapping("/propostas/{id}")
  public ResponseEntity<Void> excluir(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    proposals.excluir(user(jwt), id);
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Listar minhas propostas",
      description =
          "Somente propostas em que o autenticado participa, omitindo excluídas. Filtros status e"
              + " participacao ENVIADAS ou RECEBIDAS. page 0, size 20 até 100; sort"
              + " criadoEm,asc|desc com desempate por ID.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/propostas")
  public Pagina<PropostaSaida> listarTodas(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam(required = false) Status status,
      @RequestParam(required = false) Participacao participacao,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String sort) {
    return proposals.listar(
        user(jwt),
        user(jwt),
        status,
        participacao,
        Pages.of(page, size, sort, "criadoEm,desc", "criadoEm"));
  }

  @Operation(
      summary = "Listar propostas do próprio usuário",
      description =
          "ID deve coincidir com o autenticado. Mesmos filtros, paginação e exclusão lógica de GET"
              + " /propostas.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/usuarios/{id}/propostas")
  public Pagina<PropostaSaida> listar(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @RequestParam(required = false) Status status,
      @RequestParam(required = false) Participacao participacao,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String sort) {
    return proposals.listar(
        user(jwt),
        id,
        status,
        participacao,
        Pages.of(page, size, sort, "criadoEm,desc", "criadoEm"));
  }

  @Operation(
      summary = "Aceitar proposta",
      description =
          "Somente destinatário, em PENDENTE. Reserva livros e cancela concorrentes atomicamente.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @PatchMapping("/propostas/{id}/aceitar")
  public PropostaSaida aceitar(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return proposals.transicionar(user(jwt), id, Status.ACEITA);
  }

  @Operation(summary = "Recusar proposta", description = "Somente destinatário, em PENDENTE.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @PatchMapping("/propostas/{id}/recusar")
  public PropostaSaida recusar(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return proposals.transicionar(user(jwt), id, Status.RECUSADA);
  }

  @Operation(
      summary = "Cancelar proposta",
      description =
          "Somente proponente, em PENDENTE. Cancela mantendo a proposta visível e preservando o"
              + " histórico. Enquanto PENDENTE, o proponente também pode optar por DELETE para"
              + " excluí-la logicamente e ocultá-la. Após cancelar, DELETE não é permitido.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @PatchMapping("/propostas/{id}/cancelar")
  public PropostaSaida cancelar(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return proposals.transicionar(user(jwt), id, Status.CANCELADA);
  }

  @Operation(
      summary = "Concluir troca",
      description =
          "Qualquer participante, em ACEITA. Transfere propriedade e libera livros atomicamente.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @PatchMapping("/propostas/{id}/concluir")
  public PropostaSaida concluir(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return proposals.transicionar(user(jwt), id, Status.CONCLUIDA);
  }
}
