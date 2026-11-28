package br.edu.troca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.edu.troca.exceptions.ApiException;
import br.edu.troca.services.IsbnService;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IsbnServiceTest {

  private HttpServer server;
  private IsbnService service;
  private final AtomicInteger statusCode = new AtomicInteger(200);

  @BeforeEach
  void setUp() throws IOException {
    statusCode.set(200);
    server = HttpServer.create(new InetSocketAddress(0), 0);

    server.createContext(
        "/isbn/9788522136608.json",
        exchange -> {
          int code = statusCode.get();
          String body =
              code == 200
                  ? """
                    {
                      "title": "Cálculo - Volume 1",
                      "authors": [{"key": "/authors/OL123A"}]
                    }
                    """
                  : "{\"error\":\"unavailable\"}";
          byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(code, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });

    server.createContext(
        "/authors/OL123A.json",
        exchange -> {
          byte[] bytes = "{\"name\": \"James Stewart\"}".getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });

    server.start();
    String baseUrl = "http://localhost:" + server.getAddress().getPort();
    service = new IsbnService(baseUrl, 1000);
  }

  @AfterEach
  void tearDown() {
    if (server != null) {
      server.stop(0);
    }
  }

  @Test
  void deveConsultarOpenLibraryENormalizarIsbn() {
    var saida = service.consultar("978-85-221-3660-8");

    assertThat(saida.isbn()).isEqualTo("9788522136608");
    assertThat(saida.titulo()).isEqualTo("Cálculo - Volume 1");
    assertThat(saida.autor()).isEqualTo("James Stewart");
    assertThat(saida.origem()).isEqualTo("OPEN_LIBRARY");
    assertThat(saida.fallback()).isFalse();
  }

  @Test
  void deveUsarCacheQuandoApiExternaFalharAposConsultaAnterior() {
    var primeira = service.consultar("978-85-221-3660-8");
    assertThat(primeira.origem()).isEqualTo("OPEN_LIBRARY");

    // Simula a API externa fora do ar (500)
    statusCode.set(500);

    var segunda = service.consultar("9788522136608");
    assertThat(segunda.titulo()).isEqualTo("Cálculo - Volume 1");
    assertThat(segunda.autor()).isEqualTo("James Stewart");
    assertThat(segunda.origem()).isEqualTo("CACHE");
    assertThat(segunda.fallback()).isTrue();
  }

  @Test
  void deveRetornarFallbackSemErroQuandoApiIndisponivelECacheVazio() {
    statusCode.set(500);

    var saida = service.consultar("9788522136608");

    assertThat(saida.isbn()).isEqualTo("9788522136608");
    assertThat(saida.titulo()).isNull();
    assertThat(saida.autor()).isNull();
    assertThat(saida.origem()).isEqualTo("FALLBACK");
    assertThat(saida.fallback()).isTrue();
  }

  @Test
  void deveRejeitarIsbnInvalido() {
    assertThatThrownBy(() -> service.consultar("12345"))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("10 ou 13");
  }
}