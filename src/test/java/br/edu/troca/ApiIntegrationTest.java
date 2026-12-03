package br.edu.troca;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import br.edu.troca.dtos.Dtos.*;
import br.edu.troca.exceptions.ApiException;
import br.edu.troca.models.*;
import br.edu.troca.repositories.*;
import br.edu.troca.services.*;
import com.fasterxml.jackson.databind.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ApiIntegrationTest {
  @Container
  static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17-alpine");

  static final IsbnStub ISBN_API = new IsbnStub();

  @AfterAll
  static void closeIsbnApi() { ISBN_API.close(); }

  @DynamicPropertySource
  static void config(DynamicPropertyRegistry r) {
    r.add("app.isbn-api.base-url", ISBN_API::url);
    r.add("app.isbn-api.timeout-ms", () -> 500);
    r.add("spring.datasource.url", DB::getJdbcUrl);
    r.add("spring.datasource.username", DB::getUsername);
    r.add("spring.datasource.password", DB::getPassword);
    r.add("app.jwt-secret", () -> "chave-exclusiva-dos-testes-com-mais-de-32-bytes");
  }

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired JdbcTemplate jdbc;
  @Autowired PropostaService proposals;
  @Autowired LivroRepository books;
  @Autowired PropostaRepository proposalRepository;
  @Autowired AvaliacaoService reviews;
  @Autowired UsuarioRepository users;
  @Autowired org.springframework.security.oauth2.jwt.JwtEncoder jwtEncoder;
  static final String CATEGORY = "10000000-0000-0000-0000-000000000001";

  record Account(UUID id, String token) {}

  record Setup(Account a, Account b, UUID x, UUID y, UUID proposal) {}

  @BeforeEach
  void clean() {
    ISBN_API.reset();
    jdbc.execute("TRUNCATE avaliacoes, proposta_livros, propostas, livros, usuarios CASCADE");
    jdbc.update(
        "DELETE FROM categorias WHERE id NOT IN (?, ?, ?)",
        UUID.fromString(CATEGORY),
        UUID.fromString("10000000-0000-0000-0000-000000000002"),
        UUID.fromString("10000000-0000-0000-0000-000000000003"));
  }

  JsonNode call(MockHttpServletRequestBuilder req, Account user, Object body, int expected)
      throws Exception {
    if (user != null) req.header("Authorization", "Bearer " + user.token());
    if (body != null) req.contentType("application/json").content(json.writeValueAsBytes(body));
    var result = mvc.perform(req).andExpect(status().is(expected)).andReturn();
    String content = result.getResponse().getContentAsString();
    return content.isEmpty() ? json.nullNode() : json.readTree(content);
  }

  Account account(String name) throws Exception {
    var created =
        call(
            post("/usuarios"),
            null,
            Map.of("nome", name, "email", name + "@uni.edu", "senha", "senha1234"),
            201);
    assertThat(created.has("senha")).isFalse();
    var login =
        call(
            post("/auth/login"),
            null,
            Map.of("email", name + "@uni.edu", "senha", "senha1234"),
            200);
    assertThat(login.get("expiresIn").asLong()).isEqualTo(3600);
    assertThat(login.get("tokenType").asText()).isEqualTo("Bearer");
    return new Account(
        UUID.fromString(created.get("id").asText()), login.get("accessToken").asText());
  }

  Map<String, Object> livroInput(String title) {
    return Map.of(
        "titulo", title, "autor", "Autor de teste", "categoriaId", CATEGORY, "condicao", "USADO");
  }

  UUID livro(Account owner, String title) throws Exception {
    var res =
        mvc.perform(
                post("/livros")
                    .header("Authorization", "Bearer " + owner.token())
                    .contentType("application/json")
                    .content(json.writeValueAsBytes(livroInput(title))))
            .andExpect(status().isCreated())
            .andExpect(header().exists("Location"))
            .andReturn();
    return UUID.fromString(
        json.readTree(res.getResponse().getContentAsString()).get("id").asText());
  }

  Map<String, Object> proposalInput(UUID offered, UUID requested) {
    return Map.of(
        "livros",
        List.of(
            Map.of("livroId", offered, "lado", "OFERECIDO"),
            Map.of("livroId", requested, "lado", "SOLICITADO")));
  }

  UUID proposal(Account sender, Account recipient, UUID offered, UUID requested) throws Exception {
    return UUID.fromString(
        call(post("/propostas"), sender, proposalInput(offered, requested), 201)
            .get("id")
            .asText());
  }

  Setup setup() throws Exception {
    var a = account("ana");
    var b = account("bruno");
    var x = livro(a, "Cálculo");
    var y = livro(b, "Álgebra");
    return new Setup(a, b, x, y, proposal(a, b, x, y));
  }

  void action(Setup s, String action, Account actor, int status) throws Exception {
    call(patch("/propostas/" + s.proposal() + "/" + action), actor, null, status);
  }

  @Test
  void isbnHttpEnrichmentCacheManualPriorityAndControlledFailure() throws Exception {
    var a = account("isbn");
    String isbn = "9788522136608";
    String lookup = "/livros/isbn/" + isbn;
    call(get(lookup), null, null, 401);
    var input = new HashMap<String, Object>();
    input.put("isbn", "978-85-221-3660-8");
    input.put("categoriaId", CATEGORY);
    input.put("condicao", "USADO");
    var created = call(post("/livros"), a, input, 201);
    assertThat(created.path("titulo").asText()).isEqualTo("Cálculo - Volume 1");
    assertThat(created.path("autor").asText()).isEqualTo("James Stewart");
    assertThat(created.path("isbn").asText()).isEqualTo(isbn);
    ISBN_API.authorStatus = 503;
    var cached = call(get(lookup), a, null, 200);
    assertThat(cached.path("origem").asText()).isEqualTo("CACHE");
    assertThat(cached.path("fallback").asBoolean()).isTrue();
    ISBN_API.bookStatus = 503;
    var fromCache = call(post("/livros"), a, input, 201);
    assertThat(fromCache.path("autor").asText()).isEqualTo("James Stewart");
    input.put("titulo", "Título manual");
    var mixed = call(post("/livros"), a, input, 201);
    assertThat(mixed.path("titulo").asText()).isEqualTo("Título manual");
    assertThat(mixed.path("autor").asText()).isEqualTo("James Stewart");
    input.put("autor", "Autor manual");
    int previousRequests = ISBN_API.requests.get();
    var manual = call(put("/livros/" + created.path("id").asText()), a, input, 200);
    assertThat(manual.path("titulo").asText()).isEqualTo("Título manual");
    assertThat(manual.path("autor").asText()).isEqualTo("Autor manual");
    assertThat(ISBN_API.requests.get()).isEqualTo(previousRequests);

    // Another ISBN has no cache; partial data can still be completed manually.
    input.put("isbn", "9780131103627");
    input.remove("titulo");
    input.remove("autor");
    ISBN_API.bookStatus = 200;
    ISBN_API.book = "{\"title\":\"Título parcial\"}";
    var partial = call(get("/livros/isbn/9780131103627"), a, null, 200);
    assertThat(partial.path("origem").asText()).isEqualTo("FALLBACK");
    assertThat(partial.path("titulo").asText()).isEqualTo("Título parcial");
    assertThat(partial.path("autor").isNull()).isTrue();
    var failure = call(post("/livros"), a, input, 400);
    assertThat(failure.toString()).contains("DADOS_LIVRO_INCOMPLETOS");
    input.put("autor", "Autor informado");
    assertThat(call(post("/livros"), a, input, 201).path("autor").asText())
        .isEqualTo("Autor informado");
    call(get("/livros/isbn/123"), a, null, 400);
  }

  @Test
  void expiredTokensAndTokensWithWrongIssuerAreRejected() throws Exception {
    var a = account("ana");
    for (boolean expired : List.of(true, false)) {
      var claims =
          org.springframework.security.oauth2.jwt.JwtClaimsSet.builder()
              .subject(a.id().toString())
              .issuer(expired ? "troca-livros" : "outro-emissor")
              .issuedAt(Instant.now().minusSeconds(7200))
              .expiresAt(Instant.now().plusSeconds(expired ? -3600 : 3600))
              .build();
      String token =
          jwtEncoder
              .encode(
                  org.springframework.security.oauth2.jwt.JwtEncoderParameters.from(
                      org.springframework.security.oauth2.jwt.JwsHeader.with(
                              org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256)
                          .build(),
                      claims))
              .getTokenValue();
      var error = call(get("/livros"), new Account(a.id(), token), null, 401);
      assertThat(error.get("code").asText()).isEqualTo("NAO_AUTENTICADO");
    }
    mvc.perform(post("/usuarios").contentType("application/json").content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
        .andExpect(jsonPath("$.errors").isArray());
  }

  @Test
  void bookMetadataIsRequiredValidatedAndReturned() throws Exception {
    var a = account("ana");
    var input = new HashMap<String, Object>(livroInput("Cálculo I"));
    input.remove("autor");
    var error = call(post("/livros"), a, input, 400);
    assertThat(error.get("errors").findValuesAsText("field")).contains("autor");
    input.put("autor", " ");
    call(post("/livros"), a, input, 400);
    input.put("autor", "a".repeat(151));
    call(post("/livros"), a, input, 400);
    input.put("autor", "James Stewart");
    input.put("isbn", "1".repeat(21));
    call(post("/livros"), a, input, 400);
    input.put("isbn", "978-85-221-3660-8");
    var created = call(post("/livros"), a, input, 201);
    assertThat(created.get("autor").asText()).isEqualTo("James Stewart");
    assertThat(created.get("isbn").asText()).isEqualTo(input.get("isbn"));
    UUID id = UUID.fromString(created.get("id").asText());
    var fetched = call(get("/livros/" + id), a, null, 200);
    assertThat(fetched.get("autor")).isEqualTo(created.get("autor"));
    assertThat(fetched.get("isbn")).isEqualTo(created.get("isbn"));
    input.put("autor", "Outro autor");
    input.remove("isbn");
    var updated = call(put("/livros/" + id), a, input, 200);
    assertThat(updated.get("autor").asText()).isEqualTo("Outro autor");
    assertThat(updated.get("isbn").isNull()).isTrue();
    var b = account("bruno");
    UUID y = livro(b, "Álgebra Linear");
    var legacy =
        Map.of(
            "destinatarioId",
            b.id(),
            "itens",
            List.of(
                Map.of("itemId", id, "lado", "OFERECIDO"),
                Map.of("itemId", y, "lado", "SOLICITADO")));
    call(post("/propostas"), a, legacy, 400);
  }

  @Test
  void upgradePreservesExistingBooksOwnersAndExchangeHistory() throws Exception {
    String schema = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
    UUID a = UUID.randomUUID(),
        b = UUID.randomUUID(),
        x = UUID.randomUUID(),
        y = UUID.randomUUID(),
        p = UUID.randomUUID(),
        r = UUID.randomUUID();
    try {
      org.flywaydb.core.Flyway.configure()
          .dataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())
          .schemas(schema)
          .defaultSchema(schema)
          .target("1")
          .load()
          .migrate();
      try (var connection =
          java.sql.DriverManager.getConnection(
              DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())) {
        connection.setSchema(schema);
        var old =
            new JdbcTemplate(
                new org.springframework.jdbc.datasource.SingleConnectionDataSource(
                    connection, true));
        for (UUID user : List.of(a, b))
          old.update(
              "INSERT INTO usuarios(id,nome,email,senha,criado_em) VALUES"
                  + " (?,'Usuário',?,'hash',now())",
              user,
              user + "@uni.edu");
        old.update(
            "INSERT INTO itens(id,titulo,condicao,disponivel,dono_id,categoria_id,criado_em) VALUES"
                + " (?,'Cálculo','USADO',true,?,?,now())",
            x,
            b,
            UUID.fromString(CATEGORY));
        old.update(
            "INSERT INTO itens(id,titulo,condicao,disponivel,dono_id,categoria_id,criado_em) VALUES"
                + " (?,'Álgebra','USADO',true,?,?,now())",
            y,
            a,
            UUID.fromString(CATEGORY));
        old.update(
            "INSERT INTO propostas(id,proponente_id,destinatario_id,status,criado_em) VALUES"
                + " (?,?,?,'CONCLUIDA',now())",
            p,
            a,
            b);
        old.update(
            "INSERT INTO proposta_itens(id,proposta_id,item_id,lado,criado_em) VALUES"
                + " (?,?,?,'OFERECIDO',now())",
            UUID.randomUUID(),
            p,
            x);
        old.update(
            "INSERT INTO proposta_itens(id,proposta_id,item_id,lado,criado_em) VALUES"
                + " (?,?,?,'SOLICITADO',now())",
            UUID.randomUUID(),
            p,
            y);
        old.update(
            "INSERT INTO avaliacoes(id,proposta_id,avaliador_id,avaliado_id,nota,criado_em) VALUES"
                + " (?,?,?,?,5,now())",
            r,
            p,
            a,
            b);
        org.flywaydb.core.Flyway.configure()
            .dataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())
            .schemas(schema)
            .defaultSchema(schema)
            .load()
            .migrate();
        assertThat(old.queryForObject("SELECT dono_id FROM livros WHERE id=?", UUID.class, x))
            .isEqualTo(b);
        assertThat(old.queryForObject("SELECT autor FROM livros WHERE id=?", String.class, x))
            .isEqualTo("Autor não informado");
        assertThat(
                old.queryForObject(
                    "SELECT count(*) FROM proposta_livros WHERE proposta_id=?", Long.class, p))
            .isEqualTo(2L);
        assertThat(
                old.queryForObject(
                    "SELECT livro_id FROM proposta_livros WHERE proposta_id=? AND lado='OFERECIDO'",
                    UUID.class,
                    p))
            .isEqualTo(x);
        assertThat(old.queryForObject("SELECT status FROM propostas WHERE id=?", String.class, p))
            .isEqualTo("CONCLUIDA");
        assertThat(old.queryForObject("SELECT nota FROM avaliacoes WHERE id=?", Integer.class, r))
            .isEqualTo(5);
        assertThat(
                old.queryForObject(
                    "SELECT nome FROM categorias WHERE id=?",
                    String.class,
                    UUID.fromString(CATEGORY)))
            .isEqualTo("Didáticos");
      }
    } finally {
      jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }
  }

  @Test
  void manualSqlCreatesTheSameBookColumnsAndCategoriesAsFlyway() throws Exception {
    String schema = "manual_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.execute("CREATE SCHEMA " + schema);
    try (var connection =
        java.sql.DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())) {
      connection.setSchema(schema);
      org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(
          connection, new org.springframework.core.io.FileSystemResource("troca_livros.sql"));
      String columns =
          "SELECT"
              + " table_name,column_name,data_type,is_nullable,character_maximum_length,column_default"
              + " FROM information_schema.columns WHERE table_schema=? AND table_name <>"
              + " 'flyway_schema_history' ORDER BY table_name,column_name";
      assertThat(jdbc.queryForList(columns, schema))
          .isEqualTo(jdbc.queryForList(columns, "public"));
      assertThat(jdbc.queryForList("SELECT id,nome FROM " + schema + ".categorias ORDER BY id"))
          .isEqualTo(jdbc.queryForList("SELECT id,nome FROM categorias ORDER BY id"));
    } finally {
      jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }
  }

  @Test
  void fullFlowTransfersBooksPreservesSidesAndAcceptsTwoReviews() throws Exception {
    var s = setup();
    call(post("/propostas/" + s.proposal() + "/avaliacoes"), s.a(), Map.of("nota", 5), 409);
    action(s, "aceitar", s.b(), 200);
    assertThat(books.findById(s.x()).orElseThrow().disponivel).isFalse();
    call(put("/livros/" + s.x()), s.a(), livroInput("Alterado"), 409);
    call(delete("/livros/" + s.x()), s.a(), null, 409);
    action(s, "aceitar", s.b(), 409);
    action(s, "concluir", s.a(), 200);
    assertThat(books.findById(s.x()).orElseThrow().dono.id).isEqualTo(s.b().id());
    assertThat(books.findById(s.y()).orElseThrow().dono.id).isEqualTo(s.a().id());
    assertThat(books.findById(s.x()).orElseThrow().disponivel).isTrue();
    var view = call(get("/propostas/" + s.proposal()), s.a(), null, 200);
    assertThat(view.get("livros").findValuesAsText("lado"))
        .containsExactlyInAnyOrder("OFERECIDO", "SOLICITADO");
    action(s, "concluir", s.b(), 409);
    var review =
        call(
            post("/propostas/" + s.proposal() + "/avaliacoes"),
            s.a(),
            Map.of("nota", 5, "comentario", "Ótima troca"),
            201);
    assertThat(review.get("avaliadoId").asText()).isEqualTo(s.b().id().toString());
    call(post("/propostas/" + s.proposal() + "/avaliacoes"), s.b(), Map.of("nota", 4), 201);
    call(post("/propostas/" + s.proposal() + "/avaliacoes"), s.a(), Map.of("nota", 3), 409);
    call(delete("/livros/" + s.x()), s.b(), null, 409);
    var received = call(get("/usuarios/" + s.b().id() + "/avaliacoes"), s.a(), null, 200);
    assertThat(received.get("media").asDouble()).isEqualTo(5.0);
    assertThat(received.get("quantidadeTotal").asLong()).isEqualTo(1);
  }

  @Test
  void permissionsAndAuthentication() throws Exception {
    call(get("/livros"), null, null, 401);
    call(get("/livros").header("Authorization", "Bearer invalido"), null, null, 401);
    call(get("/v3/api-docs"), null, null, 200);
    var s = setup();
    var stranger = account("carla");
    call(put("/livros/" + s.x()), stranger, livroInput("Novo"), 403);
    call(delete("/livros/" + s.x()), stranger, null, 403);
    call(get("/propostas/" + s.proposal()), stranger, null, 403);
    call(get("/usuarios/" + s.a().id() + "/propostas"), stranger, null, 404);
    assertThat(call(get("/propostas"), stranger, null, 200).get("totalElements").asInt()).isZero();
    action(s, "aceitar", s.a(), 403);
    action(s, "recusar", s.a(), 403);
    action(s, "cancelar", s.b(), 403);
    action(s, "concluir", stranger, 403);
    call(post("/propostas/" + s.proposal() + "/avaliacoes"), stranger, Map.of("nota", 5), 403);
    call(post("/auth/login"), null, Map.of("email", "ana@uni.edu", "senha", "incorreta"), 401);
    call(post("/auth/login"), null, Map.of("email", "ausente@uni.edu", "senha", "incorreta"), 401);
    assertThat(users.findByEmail("ana@uni.edu").orElseThrow().senha).startsWith("$2");
    call(get("/livros/" + UUID.randomUUID()), s.a(), null, 404);
  }

  @Test
  void inputValidationAndNormalizedEmail() throws Exception {
    call(post("/usuarios"), null, Map.of("nome", " ", "email", "invalido", "senha", "curta"), 400);
    call(
        post("/usuarios"),
        null,
        Map.of("nome", "Ana", "email", "ana@uni.edu", "senha", "á".repeat(37)),
        400);
    var a = account("ana");
    call(
        post("/usuarios"),
        null,
        Map.of("nome", "Ana", "email", "ANA@UNI.EDU", "senha", "senha1234"),
        409);
    call(
        post("/livros"),
        a,
        Map.of("titulo", "x", "autor", "Autor", "categoriaId", CATEGORY, "condicao", "VELHO"),
        400);
    call(
        post("/livros"),
        a,
        Map.of(
            "titulo",
            "x".repeat(121),
            "autor",
            "Autor",
            "categoriaId",
            CATEGORY,
            "condicao",
            "USADO"),
        400);
    call(
        post("/livros"),
        a,
        Map.of("titulo", "x", "autor", "Autor", "categoriaId", "abc", "condicao", "USADO"),
        400);
    call(
        post("/livros"),
        a,
        Map.of(
            "titulo",
            "x",
            "autor",
            "Autor",
            "categoriaId",
            CATEGORY,
            "condicao",
            "USADO",
            "donoId",
            a.id()),
        400);
    var b = account("bruno");
    var x = livro(a, "Livro");
    var y = livro(b, "Livro B");
    var p = proposal(a, b, x, y);
    call(post("/propostas/" + p + "/avaliacoes"), a, Map.of("nota", 0), 400);
    call(post("/propostas/" + p + "/avaliacoes"), a, Map.of("nota", 4.5), 400);
    call(
        post("/propostas/" + p + "/avaliacoes"),
        a,
        Map.of("nota", 6, "comentario", "a".repeat(301)),
        400);
    call(get("/livros/abc"), a, null, 400);
    var error = call(get("/livros?sort=senha,asc"), a, null, 400);
    assertThat(error.get("code").asText()).isEqualTo("PAGINACAO_INVALIDA");
  }

  @Test
  void paginationRejectsOffsetsAboveJpaLimit() throws Exception {
    var a = account("ana");
    var error = call(get("/livros?page=2147483647&size=100"), a, null, 400);
    assertThat(error.get("code").asText()).isEqualTo("PAGINACAO_INVALIDA");
    assertThat(error.get("detail").asText()).contains("page * size", "2147483647", "JPA");
    var page = call(get("/livros?page=2147483647&size=1"), a, null, 200);
    assertThat(page.get("content").isEmpty()).isTrue();
    assertThat(page.get("page").asInt()).isEqualTo(Integer.MAX_VALUE);
  }

  @Test
  void proposalRulesAndRevalidation() throws Exception {
    var s = setup();
    call(post("/propostas"), s.a(), proposalInput(s.x(), s.x()), 409);
    call(post("/propostas"), s.a(), proposalInput(s.y(), s.x()), 409);
    call(
        post("/propostas"),
        s.a(),
        Map.of(
            "livros",
            List.of(Map.of("livroId", s.x(), "lado", "OFERECIDO"))),
        409);
    call(post("/propostas"), s.a(), proposalInput(UUID.randomUUID(), s.y()), 404);
    var changed = new HashMap<>(livroInput("Cálculo"));
    changed.put("disponivel", false);
    call(put("/livros/" + s.x()), s.a(), changed, 200);
    action(s, "aceitar", s.b(), 409);
    assertThat(proposalRepository.findById(s.proposal()).orElseThrow().status)
        .isEqualTo(Status.PENDENTE);
    assertThat(books.findById(s.y()).orElseThrow().disponivel).isTrue();
    call(post("/propostas"), s.a(), proposalInput(s.x(), s.y()), 409);
  }

  @Test
  void transitionsAndPhysicalDeletion() throws Exception {
    var s = setup();
    action(s, "concluir", s.a(), 409);
    action(s, "recusar", s.b(), 200);
    action(s, "aceitar", s.b(), 409);
    call(delete("/livros/" + s.x()), s.a(), null, 409);
    UUID second = proposal(s.a(), s.b(), s.x(), s.y());
    call(patch("/propostas/" + second + "/cancelar"), s.a(), null, 200);
    call(patch("/propostas/" + second + "/cancelar"), s.a(), null, 409);
    call(delete("/propostas/" + second), s.a(), null, 409);
    assertThat(call(get("/propostas/" + second), s.a(), null, 200).get("status").asText())
        .isEqualTo("CANCELADA");
    UUID fresh = livro(s.a(), "Sem histórico");
    call(delete("/livros/" + fresh), s.a(), null, 204);
    assertThat(books.existsById(fresh)).isFalse();
  }

  @Test
  void simultaneousAcceptancesReserveExactlyOneProposalWithoutPartialChanges() throws Exception {
    var s = setup();
    var c = account("carla");
    UUID z = livro(c, "Física");
    UUID other = proposal(c, s.b(), z, s.y());
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var start = new CountDownLatch(1);
      Callable<Integer> first =
          () -> {
            start.await();
            try {
              proposals.transicionar(s.b().id(), s.proposal(), Status.ACEITA);
              return 200;
            } catch (ApiException e) {
              return e.status;
            }
          };
      Callable<Integer> second =
          () -> {
            start.await();
            try {
              proposals.transicionar(s.b().id(), other, Status.ACEITA);
              return 200;
            } catch (ApiException e) {
              return e.status;
            }
          };
      var f = executor.submit(first);
      var g = executor.submit(second);
      start.countDown();
      assertThat(List.of(f.get(20, TimeUnit.SECONDS), g.get(20, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(200, 409);
    }
    var p = proposalRepository.findById(s.proposal()).orElseThrow();
    var q = proposalRepository.findById(other).orElseThrow();
    assertThat(List.of(p.status, q.status))
        .containsExactlyInAnyOrder(Status.ACEITA, Status.CANCELADA);
    assertThat(books.findById(s.y()).orElseThrow().disponivel).isFalse();
    assertThat(books.findById(s.x()).orElseThrow().disponivel).isEqualTo(p.status != Status.ACEITA);
    assertThat(books.findById(z).orElseThrow().disponivel).isEqualTo(q.status != Status.ACEITA);
    assertThat(books.findById(s.x()).orElseThrow().dono.id).isEqualTo(s.a().id());
    assertThat(books.findById(z).orElseThrow().dono.id).isEqualTo(c.id());
  }

  @Test
  void paginationCombinedFiltersAndStableSorting() throws Exception {
    var s = setup();
    UUID x2 = livro(s.a(), "Cálculo");
    livro(s.a(), "Outra matéria");
    String query =
        "/livros?categoriaId="
            + CATEGORY
            + "&condicao=USADO&disponivel=true&donoId="
            + s.a().id()
            + "&titulo=cálc&sort=titulo,asc&size=1";
    var first = call(get(query), s.a(), null, 200);
    var second = call(get(query + "&page=1"), s.a(), null, 200);
    assertThat(first.get("totalElements").asInt()).isEqualTo(2);
    assertThat(first.get("totalPages").asInt()).isEqualTo(2);
    assertThat(first.at("/content/0/id").asText())
        .isNotEqualTo(second.at("/content/0/id").asText());
    var sorted = List.of(s.x(), x2).stream().map(UUID::toString).sorted().toList();
    assertThat(first.at("/content/0/id").asText()).isEqualTo(sorted.getFirst());
    var literal = livro(s.a(), "100% livro");
    assertThat(
            call(get("/livros").param("titulo", "%"), s.a(), null, 200)
                .get("totalElements")
                .asInt())
        .isEqualTo(1);
    assertThat(
            call(get("/categorias?nome=DID&sort=nome,asc"), s.a(), null, 200)
                .get("totalElements")
                .asInt())
        .isEqualTo(1);
    var sent =
        call(
            get("/propostas?participacao=ENVIADAS&status=PENDENTE"),
            s.a(),
            null,
            200);
    assertThat(sent.get("totalElements").asInt()).isEqualTo(1);
    assertThat(
            call(
                    get("/propostas?participacao=RECEBIDAS"),
                    s.a(),
                    null,
                    200)
                .get("totalElements")
                .asInt())
        .isZero();
    for (String invalid :
        List.of(
            "size=101",
            "size=0",
            "page=-1",
            "sort=donoId,asc",
            "sort=titulo,up",
            "sort=titulo,asc,extra")) call(get("/livros?" + invalid), s.a(), null, 400);
    var empty = call(get("/usuarios/" + s.a().id() + "/avaliacoes"), s.a(), null, 200);
    assertThat(empty.get("media").isNull()).isTrue();
    assertThat(empty.get("quantidadeTotal").asInt()).isZero();
  }

  @Test
  void reviewAggregateIsIndependentOfPage() throws Exception {
    var s = setup();
    action(s, "aceitar", s.b(), 200);
    action(s, "concluir", s.b(), 200);
    reviews.avaliar(s.a().id(), s.proposal(), new AvaliacaoEntrada(5, null));
    UUID next = proposal(s.a(), s.b(), s.y(), s.x());
    proposals.transicionar(s.b().id(), next, Status.ACEITA);
    proposals.transicionar(s.a().id(), next, Status.CONCLUIDA);
    reviews.avaliar(s.a().id(), next, new AvaliacaoEntrada(3, null));
    var result =
        call(get("/usuarios/" + s.b().id() + "/avaliacoes?size=1&sort=nota,asc"), s.a(), null, 200);
    assertThat(result.get("media").asDouble()).isEqualTo(4.0);
    assertThat(result.get("quantidadeTotal").asInt()).isEqualTo(2);
    assertThat(result.at("/avaliacoes/content/0/nota").asInt()).isEqualTo(3);
    assertThat(result.at("/avaliacoes/totalElements").asInt()).isEqualTo(2);
  }

  @Test
  void databaseRejectsInvalidEnumsDuplicateCategoriesAndHistoricalDeletion() throws Exception {
    var s = setup();
    assertThatThrownBy(() -> jdbc.update("UPDATE livros SET condicao='INVALIDO' WHERE id=?", s.x()))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO categorias(id,nome,criado_em) VALUES (?,'didáticos',now())",
                    UUID.randomUUID()))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update("DELETE FROM livros WHERE id=?", s.x()))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "UPDATE propostas SET destinatario_id=proponente_id WHERE id=?", s.proposal()))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO proposta_livros(id,proposta_id,livro_id,lado,criado_em) VALUES"
                        + " (?,?,?,'OFERECIDO',now())",
                    UUID.randomUUID(),
                    s.proposal(),
                    s.x()))
        .isInstanceOf(DataIntegrityViolationException.class);
    action(s, "aceitar", s.b(), 200);
    action(s, "concluir", s.b(), 200);
    var a = reviews.avaliar(s.a().id(), s.proposal(), new AvaliacaoEntrada(4, null));
    assertThatThrownBy(() -> jdbc.update("UPDATE avaliacoes SET nota=6 WHERE id=?", a.id()))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO avaliacoes(id,proposta_id,avaliador_id,avaliado_id,nota,criado_em)"
                        + " VALUES (?,?,?,?,5,now())",
                    UUID.randomUUID(),
                    s.proposal(),
                    s.a().id(),
                    s.b().id()))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void userCrudProtectsProfilesAndInvalidatesDeletedAccountTokens() throws Exception {
    var a = account("ana");
    var b = account("bruno");
    var missing = UUID.randomUUID();
    call(get("/usuarios"), null, null, 401);
    var own = call(get("/usuarios/" + a.id()), a, null, 200);
    assertThat(own.get("email").asText()).isEqualTo("ana@uni.edu");
    assertThat(own.has("senha")).isFalse();
    var other = call(get("/usuarios/" + a.id()), b, null, 200);
    assertThat(other.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "nome", "curso");
    var update = Map.of("nome", "Ana Silva", "curso", "Computação");
    call(put("/usuarios/" + a.id()), b, update, 403);
    call(delete("/usuarios/" + a.id()), b, null, 403);
    call(put("/usuarios/" + a.id()), a, Map.of("nome", " "), 400);
    call(put("/usuarios/" + a.id()), a, Map.of("nome", "a".repeat(101)), 400);
    call(put("/usuarios/" + a.id()), a, Map.of("nome", "Ana", "curso", "a".repeat(101)), 400);
    call(put("/usuarios/" + a.id()), a, Map.of("nome", "Ana", "email", "novo@uni.edu"), 400);
    call(put("/usuarios/" + a.id()), a, Map.of("nome", "Ana", "senha", "nova1234"), 400);
    var updated = call(put("/usuarios/" + a.id()), a, update, 200);
    assertThat(updated.get("curso").asText()).isEqualTo("Computação");
    assertThat(updated.get("email").asText()).isEqualTo("ana@uni.edu");
    call(post("/auth/login"), null, Map.of("email", "ana@uni.edu", "senha", "senha1234"), 200);
    call(get("/usuarios/" + missing), a, null, 404);
    call(put("/usuarios/" + missing), a, update, 404);
    call(delete("/usuarios/" + missing), a, null, 404);
    call(delete("/usuarios/" + a.id()), a, null, 204);
    assertThat(users.existsById(a.id())).isFalse();
    call(get("/livros"), a, null, 401);
    call(post("/categorias"), a, Map.of("nome", "Inacessível"), 401);
    call(get("/usuarios/" + a.id()), b, null, 404);
  }

  @Test
  void userDirectoryIsForbiddenAndOwnProfileIsAvailable() throws Exception {
    var a = account("ana");
    account("bruno");
    for (String path : List.of("/usuarios", "/usuarios?nome=ana", "/usuarios?page=0&size=100"))
      call(get(path), a, null, 403);
    call(get("/usuarios/me"), null, null, 401);
    var own = call(get("/usuarios/me"), a, null, 200);
    assertThat(own.get("id").asText()).isEqualTo(a.id().toString());
    assertThat(own.get("email").asText()).isEqualTo("ana@uni.edu");
    assertThat(own.has("senha")).isFalse();
  }

  @Test
  void proposalInfersRecipientAndRejectsMixedOwnersWithoutPersisting() throws Exception {
    var a = account("ana");
    var b = account("bruno");
    var c = account("carla");
    var offered = livro(a, "Oferecido");
    var requested = livro(b, "Solicitado");
    var extra = livro(b, "Segundo solicitado");
    var foreign = livro(c, "Outro dono");
    var ownRequested = livro(a, "Próprio solicitado");
    var input = Map.of("livros", List.of(
        Map.of("livroId", offered, "lado", "OFERECIDO"),
        Map.of("livroId", requested, "lado", "SOLICITADO"),
        Map.of("livroId", extra, "lado", "SOLICITADO")));
    var created = call(post("/propostas"), a, input, 201);
    assertThat(created.get("destinatarioId").asText()).isEqualTo(b.id().toString());
    long count = proposalRepository.count();
    call(post("/propostas"), a, proposalInput(offered, ownRequested), 409);
    call(post("/propostas"), a, Map.of("livros", List.of(
        Map.of("livroId", offered, "lado", "OFERECIDO"),
        Map.of("livroId", requested, "lado", "SOLICITADO"),
        Map.of("livroId", foreign, "lado", "SOLICITADO"))), 409);
    var legacy = new HashMap<String, Object>(input);
    legacy.put("destinatarioId", c.id());
    call(post("/propostas"), a, legacy, 400);
    assertThat(proposalRepository.count()).isEqualTo(count);
    assertThat(books.findById(requested).orElseThrow().disponivel).isTrue();
  }

  @Test
  void userDeletionRejectsBooksAndHistoricalProposalsAndReviews() throws Exception {
    var s = setup();
    call(delete("/usuarios/" + s.a().id()), s.a(), null, 409);
    call(delete("/propostas/" + s.proposal()), s.a(), null, 204);
    call(delete("/usuarios/" + s.a().id()), s.a(), null, 409);
    // Remove current ownership while keeping historical references.
    jdbc.update("UPDATE livros SET dono_id=? WHERE dono_id=?", s.b().id(), s.a().id());
    call(delete("/usuarios/" + s.a().id()), s.a(), null, 409);
    assertThat(users.existsById(s.a().id())).isTrue();
  }

  @Test
  void categoryCrudValidatesNamesDuplicatesReferencesAndAuthentication() throws Exception {
    var a = account("ana");
    var b = account("bruno");
    call(post("/categorias"), null, Map.of("nome", "Teste"), 401);
    call(post("/categorias"), a, Map.of("nome", " "), 400);
    call(post("/categorias"), a, Map.of("nome", "a".repeat(61)), 400);
    var category = call(post("/categorias"), a, Map.of("nome", "  Ciências  "), 201);
    var id = category.get("id").asText();
    assertThat(category.get("nome").asText()).isEqualTo("Ciências");
    call(get("/categorias/" + id), b, null, 200);
    call(post("/categorias"), b, Map.of("nome", "ciências"), 409);
    call(put("/categorias/" + id), b, Map.of("nome", "DIDÁTICOS"), 409);
    call(put("/categorias/" + id), b, Map.of("nome", ""), 400);
    call(put("/categorias/" + id), b, Map.of("nome", "a".repeat(61)), 400);
    call(put("/categorias/" + id), b, Map.of("nome", "CIÊNCIAS"), 200);
    var listed = call(get("/categorias?nome=ciên&size=1&sort=nome,desc"), a, null, 200);
    assertThat(listed.at("/content/0/id").asText()).isEqualTo(id);
    var input = new HashMap<>(livroInput("Ciências"));
    input.put("categoriaId", id);
    var book = call(post("/livros"), a, input, 201).get("id").asText();
    call(delete("/categorias/" + id), b, null, 409);
    call(delete("/livros/" + book), a, null, 204);
    call(delete("/categorias/" + id), b, null, 204);
    call(get("/categorias/" + id), a, null, 404);
    call(put("/categorias/" + id), a, Map.of("nome", "Teste"), 404);
    call(delete("/categorias/" + id), a, null, 404);
    for (String invalid : List.of("size=101", "page=-1", "sort=criadoEm,desc"))
      call(get("/categorias?" + invalid), a, null, 400);
  }

  Map<String, Object> replacement(UUID offered, UUID requested, String message) {
    return Map.of(
        "mensagem",
        message,
        "livros",
        List.of(
            Map.of("livroId", offered, "lado", "OFERECIDO"),
            Map.of("livroId", requested, "lado", "SOLICITADO")));
  }

  @Test
  void proposalUpdateReplacesCompositionAndRollsBackEveryInvalidReplacement() throws Exception {
    var s = setup();
    var c = account("carla");
    UUID z = livro(s.a(), "Outro livro");
    String path = "/propostas/" + s.proposal();
    var valid = replacement(z, s.y(), "Nova mensagem");
    call(put(path), s.b(), valid, 403);
    call(put(path), c, valid, 403);
    var updated = call(put(path), s.a(), valid, 200);
    assertThat(updated.get("mensagem").asText()).isEqualTo("Nova mensagem");
    assertThat(updated.get("destinatarioId").asText()).isEqualTo(s.b().id().toString());
    assertThat(updated.get("livros").findValuesAsText("livroId"))
        .containsExactlyInAnyOrder(z.toString(), s.y().toString());
    for (var invalid :
        List.of(
            replacement(z, z, "Repetido"),
            replacement(s.y(), z, "Propriedade errada"),
            Map.of(
                "mensagem",
                "Um lado",
                "livros",
                List.of(Map.of("livroId", z, "lado", "OFERECIDO"))))) {
      call(put(path), s.a(), invalid, 409);
      assertThat(call(get(path), s.a(), null, 200)).isEqualTo(updated);
    }
    call(put(path), s.a(), replacement(UUID.randomUUID(), s.y(), "Ausente"), 404);
    var unavailable = new HashMap<>(livroInput("Outro livro"));
    unavailable.put("disponivel", false);
    call(put("/livros/" + z), s.a(), unavailable, 200);
    call(put(path), s.a(), valid, 409);
    assertThat(call(get(path), s.a(), null, 200)).isEqualTo(updated);
    call(put(path), s.a(), Map.of("livros", List.of()), 400);
    call(put(path), s.a(), Map.of("livros", valid.get("livros"), "mensagem", "a".repeat(301)), 400);
    var changedRecipient = new HashMap<>(valid);
    changedRecipient.put("destinatarioId", c.id());
    call(put(path), s.a(), changedRecipient, 400);
    call(put("/propostas/" + UUID.randomUUID()), s.a(), valid, 404);
    // An unchanged association can be deleted and inserted atomically.
    unavailable.put("disponivel", true);
    call(put("/livros/" + z), s.a(), unavailable, 200);
    call(put(path), s.a(), valid, 200);
    action(s, "aceitar", s.b(), 200);
    call(put(path), s.a(), valid, 409);
    call(delete(path), s.a(), null, 409);
  }

  @Test
  void proposalDeletionHidesRecordButPreservesCompositionAndParticipantFiltering()
      throws Exception {
    var s = setup();
    var c = account("carla");
    String path = "/propostas/" + s.proposal();
    call(get("/propostas"), null, null, 401);
    call(delete(path), s.b(), null, 403);
    call(delete(path), c, null, 403);
    assertThat(call(get("/propostas"), c, null, 200).get("totalElements").asInt()).isZero();
    UUID other = proposal(s.a(), s.b(), s.x(), s.y());
    var list =
        call(
            get("/propostas?status=PENDENTE&participacao=ENVIADAS&size=1&sort=criadoEm,asc"),
            s.a(),
            null,
            200);
    assertThat(list.get("totalElements").asInt()).isEqualTo(2);
    assertThat(
            call(get("/propostas?participacao=RECEBIDAS"), s.a(), null, 200)
                .get("totalElements")
                .asInt())
        .isZero();
    call(delete(path), s.a(), null, 204);
    var deleted = proposalRepository.findById(s.proposal()).orElseThrow();
    assertThat(deleted.excluida).isTrue();
    assertThat(deleted.status).isEqualTo(Status.CANCELADA);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM proposta_livros WHERE proposta_id=?",
                Integer.class,
                s.proposal()))
        .isEqualTo(2);
    call(get(path), s.a(), null, 404);
    call(delete(path), s.a(), null, 404);
    call(put(path), s.a(), replacement(s.x(), s.y(), ""), 404);
    action(s, "aceitar", s.b(), 404);
    call(post(path + "/avaliacoes"), s.a(), Map.of("nota", 5), 404);
    var remaining = call(get("/propostas"), s.a(), null, 200);
    assertThat(remaining.get("totalElements").asInt()).isEqualTo(1);
    assertThat(remaining.at("/content/0/id").asText()).isEqualTo(other.toString());
    assertThat(books.findById(s.x()).orElseThrow().disponivel).isTrue();
    call(delete("/livros/" + s.x()), s.a(), null, 409);
    call(delete("/propostas/" + UUID.randomUUID()), s.a(), null, 404);
    for (String invalid : List.of("size=101", "page=-1", "sort=mensagem,asc"))
      call(get("/propostas?" + invalid), s.a(), null, 400);
  }

  @Test
  void reviewCrudPreservesIdentityAndDeletedReviewCannotBeRecreated() throws Exception {
    var s = setup();
    var c = account("carla");
    action(s, "aceitar", s.b(), 200);
    action(s, "concluir", s.a(), 200);
    var created =
        mvc.perform(
                post("/propostas/" + s.proposal() + "/avaliacoes")
                    .header("Authorization", "Bearer " + s.a().token())
                    .contentType("application/json")
                    .content("{\"nota\":5,\"comentario\":\"Boa\"}"))
            .andExpect(status().isCreated())
            .andReturn();
    var review = json.readTree(created.getResponse().getContentAsString());
    String path = "/avaliacoes/" + review.get("id").asText();
    assertThat(created.getResponse().getHeader("Location")).isEqualTo(path);
    call(get("/avaliacoes"), null, null, 401);
    var persisted = call(get(path), c, null, 200);
    assertThat(Instant.parse(persisted.get("criadoEm").asText()))
        .isCloseTo(
            Instant.parse(review.get("criadoEm").asText()),
            org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.MICROS));
    review = persisted;
    call(put(path), s.b(), Map.of("nota", 3), 403);
    call(delete(path), c, null, 403);
    call(put(path), s.a(), Map.of("nota", 0), 400);
    call(put(path), s.a(), Map.of("nota", 4.5), 400);
    call(put(path), s.a(), Map.of("nota", 6), 400);
    call(put(path), s.a(), Map.of("nota", 3, "comentario", "a".repeat(301)), 400);
    call(put(path), s.a(), Map.of("nota", 3, "avaliadoId", c.id()), 400);
    var updated = call(put(path), s.a(), Map.of("nota", 3, "comentario", "Atualizada"), 200);
    for (String field : List.of("id", "propostaId", "avaliadorId", "avaliadoId", "criadoEm"))
      assertThat(updated.get(field)).isEqualTo(review.get(field));
    var received = call(get("/usuarios/" + s.b().id() + "/avaliacoes"), c, null, 200);
    assertThat(received.get("media").asDouble()).isEqualTo(3);
    call(delete(path), s.a(), null, 204);
    call(get(path), c, null, 404);
    call(delete(path), s.a(), null, 404);
    call(put(path), s.a(), Map.of("nota", 4), 404);
    call(post("/propostas/" + s.proposal() + "/avaliacoes"), s.a(), Map.of("nota", 4), 409);
    assertThat(
            jdbc.queryForObject(
                "SELECT excluida FROM avaliacoes WHERE id=?",
                Boolean.class,
                UUID.fromString(review.get("id").asText())))
        .isTrue();
    var empty = call(get("/usuarios/" + s.b().id() + "/avaliacoes"), c, null, 200);
    assertThat(empty.get("media").isNull()).isTrue();
    assertThat(empty.get("quantidadeTotal").asInt()).isZero();
    assertThat(empty.at("/avaliacoes/totalElements").asInt()).isZero();
    assertThat(call(get("/avaliacoes"), c, null, 200).get("totalElements").asInt()).isZero();
    String missing = "/avaliacoes/" + UUID.randomUUID();
    call(get(missing), c, null, 404);
    call(put(missing), c, Map.of("nota", 4), 404);
    call(delete(missing), c, null, 404);
  }

  @Test
  void reviewFiltersCombinedSortingAndAggregatesExcludeDeletedRecords() throws Exception {
    var s = setup();
    action(s, "aceitar", s.b(), 200);
    action(s, "concluir", s.a(), 200);
    var first =
        call(post("/propostas/" + s.proposal() + "/avaliacoes"), s.a(), Map.of("nota", 5), 201);
    call(post("/propostas/" + s.proposal() + "/avaliacoes"), s.b(), Map.of("nota", 4), 201);
    UUID next = proposal(s.a(), s.b(), s.y(), s.x());
    call(patch("/propostas/" + next + "/aceitar"), s.b(), null, 200);
    call(patch("/propostas/" + next + "/concluir"), s.a(), null, 200);
    call(post("/propostas/" + next + "/avaliacoes"), s.a(), Map.of("nota", 3), 201);
    var combined =
        call(
            get(
                "/avaliacoes?propostaId="
                    + s.proposal()
                    + "&avaliadoId="
                    + s.b().id()
                    + "&sort=nota,asc&size=1"),
            s.a(),
            null,
            200);
    assertThat(combined.get("totalElements").asInt()).isEqualTo(1);
    assertThat(combined.at("/content/0/id").asText()).isEqualTo(first.get("id").asText());
    var sorted =
        call(
            get("/avaliacoes?avaliadoId=" + s.b().id() + "&sort=nota,asc&size=1"),
            s.a(),
            null,
            200);
    assertThat(sorted.get("totalElements").asInt()).isEqualTo(2);
    assertThat(sorted.at("/content/0/nota").asInt()).isEqualTo(3);
    call(delete("/avaliacoes/" + first.get("id").asText()), s.a(), null, 204);
    var received = call(get("/usuarios/" + s.b().id() + "/avaliacoes?size=1"), s.a(), null, 200);
    assertThat(received.get("media").asDouble()).isEqualTo(3);
    assertThat(received.get("quantidadeTotal").asInt()).isEqualTo(1);
    assertThat(
            call(
                    get("/avaliacoes?propostaId=" + s.proposal() + "&avaliadoId=" + s.b().id()),
                    s.a(),
                    null,
                    200)
                .get("totalElements")
                .asInt())
        .isZero();
    for (String invalid : List.of("size=101", "page=-1", "sort=comentario,asc"))
      call(get("/avaliacoes?" + invalid), s.a(), null, 400);
  }

  @Test
  void migrationFromV2KeepsDataAndBackfillsSoftDeletionFlags() throws Exception {
    String schema = "v2_" + UUID.randomUUID().toString().replace("-", "");
    var s = setup();
    try {
      org.flywaydb.core.Flyway.configure()
          .dataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())
          .schemas(schema)
          .defaultSchema(schema)
          .target("2")
          .load()
          .migrate();
      try (var connection =
          java.sql.DriverManager.getConnection(
              DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())) {
        connection.setSchema(schema);
        var old =
            new JdbcTemplate(
                new org.springframework.jdbc.datasource.SingleConnectionDataSource(
                    connection, true));
        for (String table : List.of("usuarios", "livros", "propostas", "proposta_livros"))
          old.execute(
              "INSERT INTO "
                  + table
                  + " SELECT "
                  + (table.equals("propostas")
                      ? "id,proponente_id,destinatario_id,mensagem,status,criado_em"
                      : "*")
                  + " FROM public."
                  + table);
        old.update("UPDATE propostas SET status='CONCLUIDA'");
        UUID id = UUID.randomUUID();
        old.update(
            "INSERT INTO avaliacoes(id,proposta_id,avaliador_id,avaliado_id,nota,criado_em) VALUES"
                + " (?,?,?,?,5,now())",
            id,
            s.proposal(),
            s.a().id(),
            s.b().id());
        org.flywaydb.core.Flyway.configure()
            .dataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())
            .schemas(schema)
            .defaultSchema(schema)
            .load()
            .migrate();
        assertThat(
                old.queryForObject(
                    "SELECT excluida FROM propostas WHERE id=?", Boolean.class, s.proposal()))
            .isFalse();
        assertThat(
                old.queryForObject("SELECT excluida FROM avaliacoes WHERE id=?", Boolean.class, id))
            .isFalse();
        assertThat(old.queryForObject("SELECT count(*) FROM proposta_livros", Integer.class))
            .isEqualTo(2);
        assertThat(old.queryForObject("SELECT nota FROM avaliacoes WHERE id=?", Integer.class, id))
            .isEqualTo(5);
      }
    } finally {
      jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }
  }

  @Test
  void openApiRequestSchemasMatchJsonContracts() throws Exception {
    var api = call(get("/v3/api-docs"), null, null, 200);
    var expected = Map.ofEntries(
        Map.entry("Cadastro", "nome:string,email:string,senha:string,curso:string"),
        Map.entry("Login", "email:string,senha:string"),
        Map.entry("UsuarioAtualizacao", "nome:string,curso:string"),
        Map.entry("CategoriaEntrada", "nome:string"),
        Map.entry("LivroEntrada", "titulo:string,autor:string,isbn:string,descricao:string,condicao:string,categoriaId:string,disponivel:boolean"),
        Map.entry("PropostaEntrada", "mensagem:string,livros:array"),
        Map.entry("PropostaAtualizacao", "mensagem:string,livros:array"),
        Map.entry("LivroPropostaEntrada", "livroId:string,lado:string"),
        Map.entry("AvaliacaoEntrada", "nota:integer,comentario:string"),
        Map.entry("AvaliacaoAtualizacao", "nota:integer,comentario:string"));
    var schemas = api.path("components").path("schemas");
    for (var path : (Iterable<Map.Entry<String, JsonNode>>) () -> api.path("paths").fields()) {
      for (var operation : (Iterable<Map.Entry<String, JsonNode>>) () -> path.getValue().fields()) {
        var op = operation.getValue();
        boolean publicRoute = operation.getKey().equals("post")
            && List.of("/usuarios", "/auth/login").contains(path.getKey());
        if (publicRoute) assertThat(op.path("security").isMissingNode() || op.path("security").isEmpty()).isTrue();
        else assertThat(op.path("security").isMissingNode()
            ? api.path("security").toString() : op.path("security").toString()).contains("bearerAuth");
        for (var response : (Iterable<Map.Entry<String, JsonNode>>) () -> op.path("responses").fields()) {
          var content = response.getValue().path("content");
          if (response.getKey().equals("204")) assertThat(content.isMissingNode() || content.isEmpty()).isTrue();
          else if (response.getKey().startsWith("2")) {
            assertThat(content.has("application/json")).as("%s %s", operation.getKey(), path.getKey()).isTrue();
            assertThat(content.path("application/json").path("schema").has("$ref"))
                .as("%s %s: %s", operation.getKey(), path.getKey(), content).isTrue();
          }
          else assertThat(content.path("application/problem+json").path("schema").path("$ref").asText())
              .endsWith("/ErroHttp");
          if (response.getKey().equals("201")) assertThat(response.getValue().path("headers").has("Location")).isTrue();
        }
        for (var parameter : op.path("parameters")) {
          assertThat(parameter.path("name").asText()).isNotEqualTo("jwt");
          if (parameter.path("name").asText().equals("size")) {
            assertThat(parameter.path("schema").path("minimum").asInt()).isEqualTo(1);
            assertThat(parameter.path("schema").path("maximum").asInt()).isEqualTo(100);
          }
        }
      }
    }
    assertThat(schemas.path("ErroHttp").path("properties").fieldNames()).toIterable()
        .contains("code", "errors", "status", "detail");
    for (var entry : expected.entrySet()) {
      var properties = schemas.path(entry.getKey()).path("properties");
      var fields = new HashSet<String>();
      for (String field : entry.getValue().split(",")) {
        String[] parts = field.split(":");
        fields.add(parts[0]);
        assertThat(properties.path(parts[0]).path("type").asText())
            .as("%s.%s", entry.getKey(), parts[0]).isEqualTo(parts[1]);
      }
      assertThat(properties.fieldNames()).toIterable().containsExactlyInAnyOrderElementsOf(fields);
    }
    var book = schemas.path("LivroEntrada");
    assertThat(book.path("required")).contains(json.getNodeFactory().textNode("categoriaId"),
        json.getNodeFactory().textNode("condicao"));
    assertThat(book.path("properties").path("titulo").path("maxLength").asInt()).isEqualTo(120);
    assertThat(book.path("properties").path("autor").path("maxLength").asInt()).isEqualTo(150);
    for (String method : List.of("post", "put")) {
      String path = method.equals("post") ? "/livros" : "/livros/{id}";
      assertThat(api.path("paths").path(path).path(method).path("requestBody")
          .path("content").path("application/json").path("schema").path("$ref").asText())
          .endsWith("/LivroEntrada");
    }
  }

  @Test
  void openApiIncludesEveryCrudAndSpecificUpdateSchemas() throws Exception {
    var api = call(get("/v3/api-docs"), null, null, 200);
    assertThat(api.path("paths").has("/usuarios/{id}/propostas")).isFalse();
    assertThat(api.path("paths").path("/usuarios/me").has("get")).isTrue();
    assertThat(api.path("components").path("schemas").path("PropostaEntrada")
        .path("properties").has("destinatarioId")).isFalse();
    for (String resource : List.of("usuarios", "categorias", "livros", "propostas", "avaliacoes")) {
      assertThat(api.path("paths").path("/" + resource).has("get"))
          .isEqualTo(!resource.equals("usuarios"));
      for (String method : List.of("get", "put", "delete"))
        assertThat(api.path("paths").path("/" + resource + "/{id}").has(method)).isTrue();
    }
    for (String dto :
        List.of(
            "UsuarioAtualizacao",
            "CategoriaEntrada",
            "PropostaAtualizacao",
            "AvaliacaoAtualizacao",
            "PerfilUsuario")) assertThat(api.path("components").path("schemas").has(dto)).isTrue();
    assertThat(api.path("components").path("schemas").has("Usuario")).isFalse();
    assertThat(
            api.path("paths")
                .path("/propostas/{id}/cancelar")
                .path("patch")
                .path("description")
                .asText())
        .isEqualTo(
            "Somente proponente, em PENDENTE. Cancela mantendo a proposta visível e preservando o"
                + " histórico. Enquanto PENDENTE, o proponente também pode optar por DELETE para"
                + " excluí-la logicamente e ocultá-la. Após cancelar, DELETE não é permitido.");
  }
}
