# API de Troca de Livros Universitária

API Java 21 / Spring Boot 3.5.7, PostgreSQL, JPA, Security/JWT, Bean Validation, Flyway e OpenAPI para organizar trocas de livros entre universitários. O projeto entrega o backend, sem frontend.

## Tema

Troca de livros no ambiente universitário, incentivando a circulação de exemplares entre estudantes e o reaproveitamento de materiais de leitura e estudo.

## Integrantes

- Rafael Teixeira Serafim
- Maria Joana Apolinario Ceron
- Gabriel Bada

Contribuições registradas no Git: Rafael estruturou a base Java/Spring, banco, autenticação, fluxo de troca, testes e documentação inicial. As complementações dos contratos CRUD, permissões, exclusões lógicas, testes e documentação foram feitas pela Maria Joana. Gabriel Bada implementou a integração de consulta de ISBN com a API da Open Library (`IsbnService`), incluindo normalização, cache em memória, fallback resiliente, enriquecimento automático de metadados no cadastro de livros e suíte de testes unitários isolados.

## Problemas

O projeto busca resolver os seguintes problemas:

- Dificuldade de acesso a livros de interesse acadêmico sem comprar novos exemplares.
- Livros que ficam sem uso após uma disciplina ou leitura e poderiam atender outros estudantes.
- Dificuldade para encontrar quem possui um livro desejado e tem interesse em uma troca.
- Falta de controle sobre disponibilidade, propostas simultâneas e conclusão das trocas.
- Ausência de um histórico de trocas e avaliações que ajude os participantes a conhecer experiências anteriores.

## Domínio

O domínio é a troca de livros entre universitários. Cada usuário cadastra seus exemplares com título, autor, ISBN opcional, categoria, condição de conservação e disponibilidade. Uma proposta reúne livros oferecidos pelo proponente e livros solicitados ao destinatário.

| Conceito | Responsabilidade |
|---|---|
| Usuário | Possui livros, envia e recebe propostas e avalia trocas concluídas. |
| Livro | Representa um exemplar que pertence a um usuário e pode participar de trocas. |
| Categoria | Organiza os livros por assunto ou tipo. |
| Proposta de troca | Identifica os participantes e acompanha o estado da negociação. |
| Livro da proposta | Relaciona um exemplar à proposta e registra se foi oferecido ou solicitado. |
| Avaliação | Registra a nota e o comentário de um participante sobre o outro após a conclusão. |

Ao aceitar uma proposta, os livros são reservados. Ao concluir, a propriedade dos exemplares é transferida entre os participantes, preservando o histórico da troca. Cada participante pode avaliar a experiência uma única vez por proposta concluída.

## Diagramas

- [Modelo de dados: tabelas, campos e chaves](docs/diagramas/modelo-dados.md).
- [Relacionamentos, composição e estados do domínio](docs/diagramas/relacionamentos-dominio.md).

Os diagramas Mermaid são editáveis e usam os nomes reais da implementação. A condição do livro é o enum `Condicao`; `Avaliacao` representa a experiência da troca.

## Executar

Requisitos: JDK 21, Docker com Compose e acesso ao Maven Central na primeira execução. O Maven Wrapper baixa Maven 3.9.9; não é necessário instalar Maven. A [documentação do Boot](https://docs.spring.io/spring-boot/3.5/system-requirements.html) exige Maven >= 3.6.3; springdoc 2.8.14 segue a [matriz de compatibilidade](https://springdoc.org/v2/).

```bash
cp .env.example .env
# Edite DB_PASSWORD e JWT_SECRET; gere a chave com: openssl rand -base64 48
set -a
. ./.env
set +a
docker compose up -d --wait
./mvnw spring-boot:run
```

Swagger: http://localhost:8080/swagger-ui.html. OpenAPI: http://localhost:8080/v3/api-docs. Use `Authorize` com o token recebido no login. A assinatura HS256 exige `JWT_SECRET` com pelo menos 32 bytes UTF-8; não existe segredo padrão. Validade: 3.600 segundos, com a tolerância de relógio padrão do Spring Security. Horários são `Instant` em UTC e `TIMESTAMPTZ` no PostgreSQL. O servidor inicia na porta 8080.

Variáveis: `DB_URL` (padrão `jdbc:postgresql://localhost:5432/troca`), `DB_USER` (padrão `troca`), `DB_PASSWORD` e `JWT_SECRET` (obrigatórias). Para a integração com a Open Library, são opcionais `ISBN_API_URL` (padrão `https://openlibrary.org`) e `ISBN_API_TIMEOUT_MS` (padrão `2500`). O Compose usa o usuário/senha exportados ou lê `.env`. Para dados demonstrativos, exporte `SPRING_PROFILES_ACTIVE=dev` e `DEMO_PASSWORD` (8–72 bytes UTF-8) antes de iniciar. Esse perfil cria Ana e Bruno (`ana@universidade.edu`, `bruno@universidade.edu`) e dois livros; sem o perfil há apenas três categorias iniciais. A API inclui CRUD de usuários, categorias, livros, propostas e avaliações. Recuperação de senha, refresh token, papéis administrativos e extras ficam fora deste escopo.

## Contrato HTTP

Todas as rotas exigem `Authorization: Bearer <token>`, exceto cadastro, login e Swagger.

| Método | Rota | Comportamento |
|---|---|---|
| POST | `/usuarios` | Cadastro público; 201 |
| GET | `/usuarios/me` | Próprio perfil, incluindo email; não há diretório de usuários |
| GET | `/usuarios/{id}` | Perfil com ID, nome e curso; email somente para o titular |
| PUT | `/usuarios/{id}` | Somente titular; substitui nome e curso |
| DELETE | `/usuarios/{id}` | Somente titular e sem vínculos; 204 ou 409 |
| POST | `/auth/login` | Login público; 200 e `accessToken`, `tokenType`, `expiresIn` |
| GET | `/categorias` | Listagem de categorias |
| POST | `/categorias` | Qualquer autenticado cria; 201 |
| GET | `/categorias/{id}` | Consultar categoria |
| PUT | `/categorias/{id}` | Qualquer autenticado atualiza |
| DELETE | `/categorias/{id}` | Sem livros vinculados; 204 ou 409 |
| POST | `/livros` | Criar livro do usuário autenticado (preenche título/autor via ISBN quando encontrados); 201 |
| GET | `/livros/isbn/{isbn}` | Consultar metadados por ISBN na Open Library (com cache em memória e fallback sem erro 500); 200 |
| GET | `/livros` | Listagem de livros |
| GET | `/livros/{id}` | Consultar livro |
| PUT | `/livros/{id}` | Substituir dados editáveis; somente dono |
| DELETE | `/livros/{id}` | Excluir livro sem histórico; 204 |
| POST | `/propostas` | Criar proposta; destinatário inferido dos livros solicitados; 201 |
| GET | `/propostas` | Listar somente propostas em que participa |
| PUT | `/propostas/{id}` | Proponente substitui mensagem e livros em proposta pendente |
| DELETE | `/propostas/{id}` | Proponente exclui logicamente proposta pendente; 204 |
| GET | `/propostas/{id}` | Consultar; somente participantes |
| PATCH | `/propostas/{id}/aceitar` | Destinatário aceita proposta pendente |
| PATCH | `/propostas/{id}/recusar` | Destinatário recusa proposta pendente |
| PATCH | `/propostas/{id}/cancelar` | Proponente cancela proposta pendente |
| PATCH | `/propostas/{id}/concluir` | Qualquer participante conclui proposta aceita |
| POST | `/propostas/{id}/avaliacoes` | Avaliar troca concluída; 201 |
| GET | `/avaliacoes` | Listagem paginada de avaliações ativas |
| GET | `/avaliacoes/{id}` | Consultar avaliação ativa |
| PUT | `/avaliacoes/{id}` | Avaliador substitui nota e comentário |
| DELETE | `/avaliacoes/{id}` | Avaliador exclui logicamente; 204 |
| GET | `/usuarios/{id}/avaliacoes` | Avaliações recebidas e agregados; qualquer autenticado |

Criações retornam 201 e `Location` da rota individual do recurso, inclusive `/avaliacoes/{id}`. Consultas, atualizações e transições retornam 200; exclusões retornam 204 sem corpo.

Enums: `condicao`: `NOVO`, `SEMINOVO`, `USADO`; `lado`: `OFERECIDO`, `SOLICITADO`; `status`: `PENDENTE`, `ACEITA`, `RECUSADA`, `CANCELADA`, `CONCLUIDA`. IDs são UUID. O dono, proponente e avaliador vêm do JWT; o avaliado é o outro participante. Campos JSON desconhecidos são rejeitados.

Limites: nome 100, email 150, curso opcional 100, categoria 60, título 120, autor obrigatório 150, ISBN opcional 20, descrição opcional 1.000, mensagem/comentário opcionais 300 caracteres; senha de 8 a 72 **bytes UTF-8**; nota inteira de 1 a 5. A proposta contém de 2 a 100 livros, incluindo ao menos um de cada lado e sem repetição. Nome, título e autor não podem ser vazios. ISBN é um identificador opcional, sem unicidade entre exemplares; não há validação de dígito verificador. Email é normalizado para minúsculas; senha armazenada apenas com BCrypt e nunca exposta.

## Paginação e filtros

Todas as listagens aceitam `page` (zero inicial), `size` (20 por padrão, de 1 a 100) e um único `sort=campo,asc|desc`. A resposta tem `content`, `page`, `size`, `totalElements`, `totalPages`; sempre há desempate por ID crescente. O deslocamento `page * size` deve ser no máximo `2147483647` (`Integer.MAX_VALUE`), limite suportado pelo JPA; o valor exato é permitido. Deslocamentos superiores e campos de ordenação desconhecidos retornam 400 com código `PAGINACAO_INVALIDA`.

| Listagem | Filtros opcionais | Ordenação permitida | Padrão |
|---|---|---|---|
| Livros | `categoriaId`, `condicao`, `disponivel`, `donoId`, `titulo` | `titulo`, `criadoEm` | `criadoEm,desc` |
| Categorias | `nome` | `nome` | `nome,asc` |
| Propostas | `status`, `participacao=ENVIADAS\|RECEBIDAS` | `criadoEm` | `criadoEm,desc` |
| Avaliações | `propostaId`, `avaliadoId` | `criadoEm`, `nota` | `criadoEm,desc` |

Filtros são combinados com AND; título/nome procuram parte do texto sem distinguir maiúsculas (os caracteres `%` e `_` são literais). `GET /avaliacoes` retorna a página padrão. `GET /usuarios/{id}/avaliacoes` retorna `{ "avaliacoes": <página>, "media": 4.5, "quantidadeTotal": 2 }`; média e quantidade consideram todas as avaliações recebidas, independentemente da página. Sem avaliações ativas, `media` é `null`.

Não há listagem geral de usuários: `GET /usuarios` retorna 403 para autenticados e 401 sem autenticação. `GET /usuarios/me` retorna o próprio perfil. Para consultar o dono de um livro, use `donoId` em `GET /usuarios/{id}`; o email de outro usuário nunca é incluído.

O próprio perfil inclui também `email`; nenhum contrato expõe senha/hash. Recurso excluído ou inexistente retorna 404; filtros por IDs sem resultados retornam página vazia.

## DTOs e permissões

Controllers recebem DTOs validados, delegam regras aos services e persistência aos repositories; entidades JPA permanecem internas.

| Operação | DTO de entrada | Campos |
|---|---|---|
| Cadastro | `Cadastro` | nome, email, senha, curso opcional |
| Login | `Login` | email, senha |
| Atualizar usuário | `UsuarioAtualizacao` | nome, curso opcional |
| Criar/atualizar categoria | `CategoriaEntrada` | nome |
| Criar/atualizar livro | `LivroEntrada` | titulo, autor, isbn, descricao, condicao, categoriaId, disponivel |
| Criar proposta | `PropostaEntrada` | mensagem, livros |
| Atualizar proposta | `PropostaAtualizacao` | mensagem, livros |
| Livro na proposta | `LivroPropostaEntrada` | livroId, lado |
| Criar avaliação | `AvaliacaoEntrada` | nota, comentario |
| Atualizar avaliação | `AvaliacaoAtualizacao` | nota, comentario |

Saídas: `UsuarioSaida` no cadastro, `PerfilUsuario` nas consultas/PUT, `CategoriaSaida`, `LivroSaida`, `PropostaSaida` (inclui `LivroPropostaSaida`), `AvaliacaoSaida`, `Token`, `Pagina<T>` e `AvaliacoesRecebidas`. Campos opcionais omitidos no PUT tornam-se nulos; no livro, `disponivel` omitido mantém o valor atual.

Usuários autenticados podem consultar perfis individuais, sem diretório ou busca geral. Somente o titular altera nome/curso e exclui a própria conta; email e senha não são aceitos no PUT. Conta com livros, propostas ou avaliações (inclusive histórico excluído) retorna 409 na exclusão. A exclusão permitida é física, e JWTs daquela conta passam a retornar 401 em todas as rotas protegidas.

Qualquer autenticado mantém categorias. Nome obrigatório até 60 caracteres, removendo espaços nas extremidades e sem distinção de caixa na unicidade. Categoria usada por um livro retorna 409 na exclusão.

Na criação, o destinatário é inferido dos livros `SOLICITADO`, após bloqueá-los no banco. Todos devem pertencer ao mesmo usuário, distinto do proponente; múltiplos donos, livros próprios solicitados ou livros oferecidos de terceiros retornam 409. Não envie `destinatarioId` no POST: esse campo existe somente na resposta; na entrada é rejeitado com 400. Essa mudança quebra o contrato anterior de criação.

Somente o proponente edita ou exclui proposta pendente. PUT mantém o destinatário e substitui mensagem e toda a composição, revalidando propriedade, disponibilidade, duplicidades e livros dos dois lados antes de persistir. Uma falha mantém a mensagem e associações anteriores. `PropostaLivro` é composição: nasce e é substituída pela proposta, aparece na resposta e acompanha sua exclusão lógica, sem CRUD independente. DELETE marca `CANCELADA` e `excluida=true`, preservando os registros e suas associações; consultas, transições e atualizações posteriores retornam 404 e listagens omitem o registro. PATCH cancelar mantém a proposta visível no histórico.

Somente o avaliador altera nota/comentário ou exclui a avaliação. Proposta, avaliador e avaliado são imutáveis. DELETE marca `excluida=true`: o registro deixa consultas, média e contagem. A unicidade proposta/avaliador permanece no banco; excluir não permite avaliar novamente.

## Erros HTTP

Erros usam `application/problem+json` com `type`, `title`, `status`, `detail`, `code` e, para campos inválidos, `errors`. O campo `instance` pode identificar a rota.

| Status | Situação |
|---|---|
| 400 | JSON, campos, UUID, enum, filtros ou paginação inválidos |
| 401 | Credencial ausente, inválida, expirada ou conta excluída |
| 403 | Operação de outro titular/proponente/avaliador ou consulta de proposta por terceiro |
| 404 | Recurso inexistente ou excluído logicamente |
| 409 | Duplicidade, histórico/referência, estado incompatível ou conflito concorrente |
| 500 | Falha inesperada; mensagem pública genérica e exceção registrada no servidor |

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "Categoria possui livros vinculados",
  "code": "CONFLITO",
  "instance": "/categorias/10000000-0000-0000-0000-000000000001"
}
```

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Verifique os campos informados",
  "code": "ENTRADA_INVALIDA",
  "errors": [{"field": "nome", "message": "não deve estar em branco"}]
}
```

O erro 500 retorna `code=ERRO_INTERNO` e `detail="Erro interno no servidor"`, sem detalhes da exceção.

## Exemplo

```bash
curl -i http://localhost:8080/usuarios -H 'Content-Type: application/json' \
  -d '{"nome":"Ana","email":"ana@universidade.edu","senha":"senha-segura","curso":"Computação"}'
curl http://localhost:8080/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"ana@universidade.edu","senha":"senha-segura"}'
# Copie accessToken do login:
TOKEN='substitua-pelo-token'
curl -i http://localhost:8080/livros -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"titulo":"Cálculo I","autor":"James Stewart","condicao":"USADO","categoriaId":"10000000-0000-0000-0000-000000000001"}'
curl 'http://localhost:8080/livros?condicao=USADO&disponivel=true&sort=titulo,asc&size=20' \
  -H "Authorization: Bearer $TOKEN"
```

Exemplo de proposta (substitua os UUIDs pelos usuários/livros criados; em perfil `dev`, esses IDs são os de Ana, Bruno e seus livros):

```json
{
  "mensagem": "Vamos trocar nossos livros?",
  "livros": [
    {"livroId": "30000000-0000-0000-0000-000000000001", "lado": "OFERECIDO"},
    {"livroId": "30000000-0000-0000-0000-000000000002", "lado": "SOLICITADO"}
  ]
}
```

Envie esse JSON a `POST /propostas` autenticado como Ana. Bruno chama `PATCH /propostas/{id}/aceitar`; Ana ou Bruno chama `PATCH /propostas/{id}/concluir`. Cada um então envia `{"nota":5,"comentario":"Ótima troca"}` a `POST /propostas/{id}/avaliacoes`.

O fluxo completo também é executável, sem copiar tokens e sem bibliotecas Python externas:

```bash
python3 scripts/smoke.py
# Opcional: BASE_URL=http://localhost:8081 python3 scripts/smoke.py
```

O script cria dados demonstrativos com identificadores únicos, cobre CRUD, permissões, filtros, validação, edição atômica, exclusões lógicas e o fluxo completo com transferência e avaliações. A saída JSON contém apenas requisições/status e respostas públicas selecionadas; não inclui tokens nem credenciais. Os dados históricos ficam no banco. Veja o [roteiro e as evidências reproduzíveis](docs/evidencias/README.md).

## Regras e concorrência

Criar e aceitar exige disponibilidade e propriedade correta de todos os livros. Aceitar reserva todos os livros e cancela outras propostas pendentes que compartilhem qualquer um deles. Não se pode alterar livro reservado. Livros com qualquer histórico de proposta não podem ser excluídos. Alterações em propostas pendentes são permitidas; a aceitação revalida os dados. Concluir transfere a propriedade ao participante oposto e restaura a disponibilidade; os lados originais ficam preservados. Repetir transições ou avaliações retorna 409.

No cadastro e atualização de livros, o enriquecimento externo precede o bloqueio. As mutações de usuários, categorias, livros, propostas e avaliações adquirem um bloqueio pessimista transacional consultivo do PostgreSQL (`pg_advisory_xact_lock`), compartilhado entre instâncias, e depois bloqueiam os livros por UUID em ordem determinística (`FOR UPDATE`). O bloqueio global simplifica a garantia de ausência de reservas/transferências parciais e evita ciclos entre propostas que compartilham livros; em contrapartida, serializa essas mutações. Para este escopo acadêmico, prioriza consistência sobre vazão. Leituras continuam concorrentes. O timeout de espera é 10 segundos; conflitos de persistência são traduzidos para 409, com rollback integral. A leitura dos agregados de avaliações usa snapshot consistente.

## Banco e migrações

Flyway aplica as migrações em `src/main/resources/db/migration/`; Hibernate usa apenas `validate`. Há seis tabelas: `usuarios`, `categorias`, `livros`, `propostas`, `proposta_livros`, `avaliacoes`. Há restrições para enums, notas, participantes distintos, email normalizado e único, categoria sem distinção de caixa, pares proposta/livro e proposta/avaliador. Chaves estrangeiras preservam o histórico.

A V1 original é mantida para preservar o checksum de bancos já inicializados. A V2 renomeia as tabelas para `livros`/`proposta_livros` e a referência para `livro_id`, adiciona autor e ISBN e ajusta as categorias iniciais para Didáticos, Literatura e Tecnologia. UUIDs, proprietários, propostas e avaliações são preservados. Livros anteriores recebem o marcador `Autor não informado`; o dono pode preencher o autor pela atualização do livro, respeitando as regras de reserva. O contrato HTTP atual usa `/livros`, `livros` e `livroId`. Clientes da versão anterior precisam atualizar os caminhos/campos e fazer login novamente para obter tokens com o emissor `troca-livros`.

A V3 acrescenta `excluida BOOLEAN NOT NULL DEFAULT false` a propostas e avaliações, preservando dados e unicidade. V1/V2 permanecem intactas. Testes verificam a atualização V2→V3 com histórico e a equivalência de colunas, tipos, nulabilidade, valores padrão e categorias do SQL manual.

`troca_livros.sql` contém o mesmo esquema e categorias, em transação, para criação manual. **Escolha um método**:

- Recomendado: banco vazio e Flyway habilitado (padrão).
- Manual: execute `psql "$URL_POSTGRES" -v ON_ERROR_STOP=1 -f troca_livros.sql` em banco vazio e inicie a API com `SPRING_FLYWAY_ENABLED=false`. `URL_POSTGRES` usa URI PostgreSQL, não JDBC. Não execute a migração Flyway sobre esse banco sem um procedimento de baseline deliberado.

## Carta-desafio: integração de ISBN com fallback

História: como estudante, quero informar o ISBN para obter título e autor automaticamente, mantendo a opção de completar ou corrigir os dados manualmente quando o catálogo estiver indisponível ou incompleto.

Critérios de aceite:

- `GET /livros/isbn/{isbn}` autenticado normaliza o ISBN removendo separadores e aceita comprimento 10 ou 13; comprimento inválido retorna `400 ISBN_INVALIDO`.
- `POST /livros` e `PUT /livros/{id}` consultam o catálogo quando há ISBN e falta título ou autor. Categoria e condição continuam obrigatórias. Valores manuais não vazios têm prioridade, inclusive sobre o cache; com ambos preenchidos não há chamada externa.
- A consulta aceita apenas strings não vazias após `strip`, com até 120 caracteres para título e 150 para autor ou `by_statement`. Tipos JSON incompatíveis e textos maiores são tratados como ausentes, sem conversão ou truncamento. Busca o primeiro autor; se não obtiver nome válido, tenta `by_statement`.
- Um par completo válido vindo do catálogo retorna `origem=OPEN_LIBRARY`, `fallback=false` e atualiza o cache. Somente esses pares entram no cache.
- Em falha externa ou resposta parcial, campos válidos externos são preservados e os ausentes são completados pelo último par completo do cache: `origem=CACHE`, `fallback=true`. Respostas parciais não sobrescrevem o cache.
- Sem cache suficiente, retorna os campos válidos disponíveis, com ausentes em `null`, `origem=FALLBACK` e `fallback=true`. A consulta retorna 200 mesmo em indisponibilidade; o cliente pode solicitar complementação manual.
- Cadastro/atualização que ainda não obtenha título e autor retorna `400 DADOS_LIVRO_INCOMPLETOS`. Falhas externas não causam erro 500 nem persistência parcial.
- As chamadas externas acontecem antes de adquirir o `MutationLock`. Os timeouts de conexão e leitura são configuráveis por `ISBN_API_TIMEOUT_MS` (padrão 2500 ms) para cada chamada HTTP; livro e autor podem exigir duas chamadas sequenciais.

Limitações: cache em memória por instância, sem expiração ou limite de entradas, perdido ao reiniciar e não compartilhado entre réplicas. Cada consulta tenta primeiro o catálogo. Não se valida dígito verificador nem se agregam múltiplos autores. O catálogo pode estar incompleto ou incorreto; a prioridade manual permite correções. Não são importadas capas, categorias ou descrições. ISBN não identifica um exemplar único.

### Exemplos reproduzíveis sem depender da Open Library

O provedor local usa somente Python 3. Em um terminal:

```bash
python3 scripts/isbn-demo.py
```

Em outro, com as variáveis de banco e JWT configuradas conforme “Executar”, inicie a API apontando para ele:

```bash
ISBN_API_URL=http://127.0.0.1:8099 ISBN_API_TIMEOUT_MS=500 ./mvnw spring-boot:run
```

Use `TOKEN` obtido no login do exemplo anterior. A categoria abaixo já existe após as migrações. Sucesso: consulta retorna `OPEN_LIBRARY`, `fallback=false`; cadastro retorna 201 com título “Cálculo - Volume 1” e autor “James Stewart”, sem informar esses campos:

```bash
curl -sS http://localhost:8080/livros/isbn/978-85-221-3660-8 \
  -H "Authorization: Bearer $TOKEN"
curl -i http://localhost:8080/livros -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"isbn":"9788522136608","categoriaId":"10000000-0000-0000-0000-000000000001","condicao":"USADO"}'
```

Sobrescrita manual: retorna 201 preservando “Minha edição” e “Autor informado”. Para combinar manual e catálogo/cache, omita apenas um dos dois campos:

```bash
curl -i http://localhost:8080/livros -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"isbn":"9788522136608","titulo":"Minha edição","autor":"Autor informado","categoriaId":"10000000-0000-0000-0000-000000000001","condicao":"USADO"}'
```

Indisponibilidade configurada: interrompa somente o provedor local com Ctrl+C e reinicie-o no modo 503. Mantenha a API em execução para preservar o cache:

```bash
python3 scripts/isbn-demo.py --unavailable
```

Repita a consulta e o cadastro com `9788522136608`: a consulta retorna `CACHE`, `fallback=true`, e o cadastro continua retornando 201. Um ISBN diferente, ainda não consultado, demonstra o caso sem cache:

```bash
curl -sS http://localhost:8080/livros/isbn/9780131103627 \
  -H "Authorization: Bearer $TOKEN"
curl -i http://localhost:8080/livros -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"isbn":"9780131103627","categoriaId":"10000000-0000-0000-0000-000000000001","condicao":"USADO"}'
```

A consulta retorna `FALLBACK`, `fallback=true`, título/autor nulos; o cadastro retorna 400 controlado. Acrescentar título e autor manuais permite cadastrar mesmo com o provedor indisponível. Para usar novamente o catálogo real, reinicie a API sem `ISBN_API_URL`.

## Verificar

```bash
./mvnw verify
```
Os testes exigem Docker funcional e usam PostgreSQL 17 real via Testcontainers, sem substituição por H2 e sem omitir testes quando Docker estiver indisponível. Não precisam de `.env` nem de banco prévio: JWT e credenciais são exclusivos dos testes. A suíte preserva os 17 testes originais e amplia a cobertura para todos os CRUDs novos, privacidade de perfis, revogação de acesso de contas excluídas, composição atômica, exclusões lógicas, 500 público genérico, Swagger e migração V2→V3. Cobre também migração/validação JPA, fluxo HTTP completo, regras dos services, concorrência de aceitações, rollback, permissões, validação, unicidade, restrições SQL, filtros, paginação/ordenação, histórico, agregados e os testes unitários isolados do `IsbnService` (com `HttpServer` local para consulta externa, cache, respostas parciais, tipos JSON inválidos, limites, timeout e ISBN inválido). O fluxo HTTP cobre cadastro por ISBN, cache, prioridade manual e 400 controlado sem metadados suficientes, com provedor HTTP local e PostgreSQL real.

No Docker Desktop para Linux, se o socket não for detectado automaticamente:

```bash
export DOCKER_HOST="unix://$HOME/.docker/desktop/docker.sock"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
./mvnw verify
```

Se o Maven global tiver um mirror corporativo indisponível, use um `settings.xml` pessoal que aponte para Maven Central (`./mvnw -s /caminho/settings.xml verify`). O projeto não modifica configurações globais.
