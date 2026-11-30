package br.edu.troca.services;

import br.edu.troca.dtos.Dtos.IsbnConsultaSaida;
import br.edu.troca.exceptions.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class IsbnService {
  private static final Logger log = LoggerFactory.getLogger(IsbnService.class);

  private final RestClient client;
  private final Map<String, Metadados> cache = new ConcurrentHashMap<>();

  public record Metadados(String titulo, String autor) {}

  public IsbnService(
      @Value("${app.isbn-api.base-url:https://openlibrary.org}") String baseUrl,
      @Value("${app.isbn-api.timeout-ms:2500}") int timeoutMs) {
    var factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(Duration.ofMillis(timeoutMs));
    factory.setReadTimeout(Duration.ofMillis(timeoutMs));
    this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
  }

  public static String normalizar(String isbn) {
    if (isbn == null) return "";
    return isbn.replaceAll("[^0-9Xx]", "").toUpperCase();
  }

  public IsbnConsultaSaida consultar(String isbnBruto) {
    String isbn = normalizar(isbnBruto);
    if (isbn.length() != 10 && isbn.length() != 13) {
      throw new ApiException(400, "ISBN_INVALIDO", "ISBN deve conter 10 ou 13 dígitos");
    }

    String titulo = null;
    String autor = null;
    try {
      JsonNode book = client.get().uri("/isbn/{isbn}.json", isbn).retrieve().body(JsonNode.class);
      if (book != null) {
        titulo = limpar(book.path("title"), 120);
        autor = buscarAutor(book);

        if (titulo != null && autor != null) {
          var meta = new Metadados(titulo, autor);
          cache.put(isbn, meta);
          return new IsbnConsultaSaida(isbn, titulo, autor, "OPEN_LIBRARY", false);
        }
      }
    } catch (Exception e) {
      log.warn("Falha ao consultar API externa para ISBN {}: {}", isbn, e.getMessage());
    }

    var cached = cache.get(isbn);
    if (cached != null) {
      return new IsbnConsultaSaida(
          isbn,
          titulo != null ? titulo : cached.titulo(),
          autor != null ? autor : cached.autor(),
          "CACHE",
          true);
    }
    return new IsbnConsultaSaida(isbn, titulo, autor, "FALLBACK", true);
  }

  private String buscarAutor(JsonNode book) {
    JsonNode authors = book.path("authors");
    if (authors.isArray() && !authors.isEmpty()) {
      String key = limpar(authors.get(0).path("key"), 200);
      if (key != null && key.startsWith("/authors/")) {
        try {
          JsonNode authorNode = client.get().uri(key + ".json").retrieve().body(JsonNode.class);
          if (authorNode != null) {
            String nome = limpar(authorNode.path("name"), 150);
            if (nome != null) return nome;
          }
        } catch (Exception e) {
          log.warn("Falha ao consultar autor {}: {}", key, e.getMessage());
        }
      }
    }
    return limpar(book.path("by_statement"), 150);
  }

  private static String limpar(JsonNode valor, int max) {
    if (!valor.isTextual()) return null;
    String s = valor.textValue().strip();
    return s.isEmpty() || s.length() > max ? null : s;
  }
}
