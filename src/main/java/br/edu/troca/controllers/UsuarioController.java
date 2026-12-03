package br.edu.troca.controllers;

import br.edu.troca.dtos.Dtos.*;
import br.edu.troca.services.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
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
public class UsuarioController {
  private final UsuarioService users;

  public UsuarioController(UsuarioService u) {
    users = u;
  }

  @Operation(
      summary = "Cadastrar usuário",
      description =
          "Cadastro público. Email único normalizado; senha BCrypt nunca exposta. Retorna 201 e"
              + " Location /usuarios/{id}.")
  @ApiResponse(responseCode = "201", description = "Criado",
      headers = @Header(name = "Location", description = "URI do recurso criado",
          schema = @Schema(type = "string", format = "uri")))
  @PostMapping("/usuarios")
  @SecurityRequirements
  public ResponseEntity<UsuarioSaida> cadastrar(@Valid @RequestBody Cadastro in) {
    var u = users.cadastrar(in);
    return ResponseEntity.created(URI.create("/usuarios/" + u.id())).body(u);
  }

  @Operation(summary = "Consultar o próprio perfil", description = "Inclui o email do titular.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/usuarios/me")
  public PerfilUsuario proprioPerfil(@AuthenticationPrincipal Jwt jwt) {
    var id = UUID.fromString(jwt.getSubject());
    return users.consultar(id, id);
  }

  @Operation(
      summary = "Consultar perfil",
      description = "Qualquer autenticado vê id, nome e curso; email somente para o titular.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @GetMapping("/usuarios/{id}")
  public PerfilUsuario consultar(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return users.consultar(UUID.fromString(jwt.getSubject()), id);
  }

  @Operation(
      summary = "Atualizar o próprio perfil",
      description = "Somente o titular. Substitui nome e curso; email e senha não são aceitos.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @PutMapping("/usuarios/{id}")
  public PerfilUsuario atualizar(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @Valid @RequestBody UsuarioAtualizacao in) {
    return users.atualizar(UUID.fromString(jwt.getSubject()), id, in);
  }

  @Operation(
      summary = "Excluir a própria conta",
      description =
          "Exclusão física somente sem livros, propostas ou avaliações vinculados, incluindo"
              + " histórico excluído. Caso contrário 409. Tokens da conta excluída passam a"
              + " retornar 401.")
  @ApiResponse(responseCode = "204", description = "Sucesso", content = @Content)
  @DeleteMapping("/usuarios/{id}")
  public ResponseEntity<Void> excluir(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    users.excluir(UUID.fromString(jwt.getSubject()), id);
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Autenticar usuário",
      description = "Credenciais válidas retornam JWT Bearer por 3600 segundos.")
  @ApiResponse(responseCode = "200", description = "Sucesso")
  @PostMapping("/auth/login")
  @SecurityRequirements
  public Token login(@Valid @RequestBody Login in) {
    return users.login(in);
  }
}
