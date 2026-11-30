package br.edu.troca;

import static org.assertj.core.api.Assertions.*;

import br.edu.troca.dtos.Dtos.IsbnConsultaSaida;
import br.edu.troca.exceptions.ApiException;
import br.edu.troca.services.IsbnService;
import java.time.Duration;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IsbnServiceTest {
  private IsbnStub stub;
  private IsbnService service;
  private static final String ISBN = "9788522136608";

  @BeforeEach
  void setUp() {
    stub = new IsbnStub();
    service = new IsbnService(stub.url(), 200);
  }

  @AfterEach
  void tearDown() { stub.close(); }

  @Test
  void deveConsultarOpenLibraryENormalizarIsbn() {
    var saida = service.consultar("978-85-221-3660-8");
    assertThat(saida).isEqualTo(new IsbnConsultaSaida(ISBN, "Cálculo - Volume 1", "James Stewart", "OPEN_LIBRARY", false));
  }

  @Test
  void deveUsarCacheQuandoApiExternaFalharAposConsultaAnterior() {
    service.consultar(ISBN);
    stub.bookStatus = 503;
    assertCache(service.consultar(ISBN), "Cálculo - Volume 1", "James Stewart");
  }

  @Test
  void falhaSomenteDoAutorCompletaComCacheSemSubstituirParCompleto() {
    service.consultar(ISBN);
    stub.book = "{\"title\":\"Título atualizado\",\"authors\":[{\"key\":\"/authors/OL123A\"}]}";
    stub.authorStatus = 503;
    assertCache(service.consultar(ISBN), "Título atualizado", "James Stewart");
    stub.bookStatus = 503;
    assertCache(service.consultar(ISBN), "Cálculo - Volume 1", "James Stewart");
  }

  @Test
  void respostaSomenteComAutorCompletaTituloDoCache() {
    service.consultar(ISBN);
    stub.book = "{\"by_statement\":\" Outro autor \"}";
    assertCache(service.consultar(ISBN), "Cálculo - Volume 1", "Outro autor");
  }

  @Test
  void parcialSemCachePreservaCampoValidoMasNaoEntraNoCache() {
    stub.authorStatus = 503;
    assertThat(service.consultar(ISBN)).isEqualTo(new IsbnConsultaSaida(ISBN, "Cálculo - Volume 1", null, "FALLBACK", true));
    stub.bookStatus = 503;
    assertThat(service.consultar(ISBN)).isEqualTo(new IsbnConsultaSaida(ISBN, null, null, "FALLBACK", true));
  }

  @ParameterizedTest
  @ValueSource(strings = {"123", "true", "{}", "[]", "null", "\"   \""})
  void tiposInvalidosOuVaziosNaoViramMetadados(String value) {
    stub.book = "{\"title\":" + value + ",\"authors\":[{\"key\":\"/authors/OL123A\"}],\"by_statement\":" + value + "}";
    stub.author = "{\"name\":" + value + "}";
    assertThat(service.consultar(ISBN)).isEqualTo(new IsbnConsultaSaida(ISBN, null, null, "FALLBACK", true));
    stub.bookStatus = 503;
    assertThat(service.consultar(ISBN).origem()).isEqualTo("FALLBACK");
  }

  @Test
  void limitesSaoAplicadosAposStripSemTruncamento() {
    stub.book = "{\"title\":\" " + "t".repeat(120) + " \",\"by_statement\":\" " + "a".repeat(150) + " \"}";
    assertThat(service.consultar(ISBN)).isEqualTo(new IsbnConsultaSaida(ISBN, "t".repeat(120), "a".repeat(150), "OPEN_LIBRARY", false));
    // Fresh service ensures an invalid oversized pair cannot be cached.
    service = new IsbnService(stub.url(), 200);
    stub.book = "{\"title\":\"" + "t".repeat(121) + "\",\"by_statement\":\"" + "a".repeat(151) + "\",\"authors\":[{\"key\":\"/authors/OL123A\"}]}";
    stub.author = "{\"name\":\"" + "a".repeat(151) + "\"}";
    assertThat(service.consultar(ISBN)).isEqualTo(new IsbnConsultaSaida(ISBN, null, null, "FALLBACK", true));
  }

  @Test
  void autorInvalidoPodeSerSubstituidoPorByStatementValido() {
    stub.author = "{\"name\":false}";
    stub.book = "{\"title\":\" Livro \",\"authors\":[{\"key\":\"/authors/OL123A\"}],\"by_statement\":\" Autor \"}";
    assertThat(service.consultar(ISBN)).isEqualTo(new IsbnConsultaSaida(ISBN, "Livro", "Autor", "OPEN_LIBRARY", false));
  }

  @Test
  void timeoutConfiguravelDoLivroRetornaFallbackOuCache() {
    service = new IsbnService(stub.url(), 50);
    stub.bookDelay = 400;
    assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
      assertThat(service.consultar(ISBN).origem()).isEqualTo("FALLBACK");
    });
    stub.bookDelay = 0;
    service.consultar(ISBN);
    stub.bookDelay = 400;
    assertCache(service.consultar(ISBN), "Cálculo - Volume 1", "James Stewart");
  }

  @Test
  void timeoutDoAutorPreservaTituloSemCache() {
    stub.authorDelay = 500;
    assertThat(service.consultar(ISBN)).isEqualTo(new IsbnConsultaSaida(ISBN, "Cálculo - Volume 1", null, "FALLBACK", true));
  }

  @Test
  void deveRejeitarIsbnInvalido() {
    assertThatThrownBy(() -> service.consultar("12345")).isInstanceOf(ApiException.class).hasMessageContaining("10 ou 13");
    assertThat(stub.requests.get()).isZero();
  }

  private static void assertCache(IsbnConsultaSaida saida, String titulo, String autor) {
    assertThat(saida).isEqualTo(new IsbnConsultaSaida(ISBN, titulo, autor, "CACHE", true));
  }

  private static void assertTimeoutPreemptively(Duration duration, org.junit.jupiter.api.function.Executable body) {
    Assertions.assertTimeoutPreemptively(duration, body);
  }
}
