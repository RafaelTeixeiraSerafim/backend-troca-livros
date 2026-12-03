package br.edu.troca.dtos;

import br.edu.troca.models.*;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Page;

public final class Dtos {
  private Dtos() {}

  public record Cadastro(
      @NotBlank @Size(max = 100) String nome,
      @NotBlank @Email @Size(max = 150) String email,
      @Schema(format = "password", description = "Senha de 8 a 72 bytes UTF-8; nunca retornada.", accessMode = Schema.AccessMode.WRITE_ONLY)
      @NotBlank @Senha String senha,
      @Size(max = 100) String curso) {}

  @Schema(description = "Altera nome e curso do titular. Omitir curso o torna nulo; email e senha não são aceitos.")
  public record UsuarioAtualizacao(
      @NotBlank @Size(max = 100) String nome, @Size(max = 100) String curso) {}

  public record PerfilUsuario(
      UUID id,
      String nome,
      String curso,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String email) {
    public static PerfilUsuario of(Usuario u, UUID autenticado) {
      return new PerfilUsuario(u.id, u.nome, u.curso, u.id.equals(autenticado) ? u.email : null);
    }
  }

  public record CategoriaEntrada(@NotBlank @Size(max = 60) String nome) {}

  @Schema(description = "Substitui mensagem e composição de proposta pendente; destinatário permanece fixo. Omitir mensagem a torna nula.")
  public record PropostaAtualizacao(
      @Size(max = 300) String mensagem,
      @NotEmpty @Size(max = 100) List<@NotNull @Valid LivroPropostaEntrada> livros) {}

  @Schema(description = "Substitui nota e comentário do avaliador; omitir comentário o torna nulo.")
  public record AvaliacaoAtualizacao(
      @NotNull @Min(1) @Max(5) Integer nota, @Size(max = 300) String comentario) {}

  public record Login(
      @NotBlank @Email @Size(max = 150) String email,
      @Schema(format = "password", description = "Senha de 8 a 72 bytes UTF-8; nunca retornada.", accessMode = Schema.AccessMode.WRITE_ONLY)
      @NotBlank @Senha String senha) {}

  public record Token(String accessToken, String tokenType, long expiresIn) {}

  public record UsuarioSaida(UUID id, String nome, String email, String curso) {
    public static UsuarioSaida of(Usuario u) {
      return new UsuarioSaida(u.id, u.nome, u.email, u.curso);
    }
  }

  @MetadadosLivro
  public record LivroEntrada(
      @Schema(description = "Título manual; obrigatório se o ISBN não fornecer o dado.", example = "Cálculo I")
      @Size(max = 120) String titulo,
      @Schema(description = "Autor manual; obrigatório se o ISBN não fornecer o dado.", example = "James Stewart")
      @Size(max = 150) String autor,
      @Schema(description = "ISBN opcional. Completa título/autor ausentes pelo catálogo ou cache; valores manuais têm prioridade.", example = "978-85-221-3660-8")
      @Size(max = 20) String isbn,
      @Size(max = 1000) String descricao,
      @NotNull Condicao condicao,
      @NotNull UUID categoriaId,
      @Schema(description = "Na criação, padrão true; no PUT, omitir mantém o valor atual.")
      Boolean disponivel) {}

  public record LivroSaida(
      UUID id,
      String titulo,
      String autor,
      String isbn,
      String descricao,
      Condicao condicao,
      boolean disponivel,
      UUID donoId,
      UUID categoriaId,
      Instant criadoEm) {
    public static LivroSaida of(Livro i) {
      return new LivroSaida(
          i.id,
          i.titulo,
          i.autor,
          i.isbn,
          i.descricao,
          i.condicao,
          i.disponivel,
          i.dono.id,
          i.categoria.id,
          i.criadoEm);
    }
  }

  public record CategoriaSaida(UUID id, String nome) {
    public static CategoriaSaida of(Categoria c) {
      return new CategoriaSaida(c.id, c.nome);
    }
  }

  public record LivroPropostaEntrada(@NotNull UUID livroId, @NotNull Lado lado) {}

  @Schema(description = "Destinatário inferido dos livros solicitados, todos do mesmo dono e distinto do proponente. Não envie destinatarioId.")
  public record PropostaEntrada(
      @Size(max = 300) String mensagem,
      @NotEmpty @Size(max = 100) List<@NotNull @Valid LivroPropostaEntrada> livros) {}

  public record LivroPropostaSaida(UUID livroId, Lado lado) {}

  public record PropostaSaida(
      UUID id,
      UUID proponenteId,
      UUID destinatarioId,
      String mensagem,
      Status status,
      Instant criadoEm,
      List<LivroPropostaSaida> livros) {}

  public record AvaliacaoEntrada(
      @NotNull @Min(1) @Max(5) Integer nota, @Size(max = 300) String comentario) {}

  public record AvaliacaoSaida(
      UUID id,
      UUID propostaId,
      UUID avaliadorId,
      UUID avaliadoId,
      int nota,
      String comentario,
      Instant criadoEm) {
    public static AvaliacaoSaida of(Avaliacao a) {
      return new AvaliacaoSaida(
          a.id, a.proposta.id, a.avaliador.id, a.avaliado.id, a.nota, a.comentario, a.criadoEm);
    }
  }

  public record Pagina<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
    public static <T> Pagina<T> of(Page<T> p) {
      return new Pagina<>(
          p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
    }
  }

  public record AvaliacoesRecebidas(
      Pagina<AvaliacaoSaida> avaliacoes, Double media, long quantidadeTotal) {}

  public enum Participacao {
    ENVIADAS,
    RECEBIDAS
  }

  public record IsbnConsultaSaida(
      String isbn, String titulo, String autor, String origem, boolean fallback) {}
}
