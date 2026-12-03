# Evidências reproduzíveis

Validação realizada em 23/11/2026 com Java 21 e PostgreSQL 17 real. A aplicação foi iniciada sem perfil dev em banco vazio, aplicando V1, V2 e V3 pelo Flyway. O roteiro realizou **68 requisições HTTP** com sucesso, incluindo os erros esperados. O banco temporário foi removido após a execução.

- [http.json](http.json): métodos, rotas, status e respostas selecionadas da execução real.
- [verificacao.txt](verificacao.txt): resumo do Maven e dos testes, sem dados de conexão.

As evidências acima são históricas: o contrato atual remove a listagem geral de usuários e infere o destinatário pelos livros solicitados. O roteiro atualizado verifica essas regras; os arquivos de 23/11 não representam esses novos contratos.

Para repetir desde um banco vazio, siga a seção **Executar** do README na raiz. O volume do Compose deve ser novo; um nome de projeto diferente cria outro volume, desde que a porta 5432 esteja disponível:

```bash
cp .env.example .env
# Preencha os valores obrigatórios no .env conforme o README.
set -a
. ./.env
set +a
docker compose -p troca-evidencias up -d --wait
./mvnw verify
java -jar target/troca-livros-1.0.0.jar
```

Em outro terminal:

```bash
python3 scripts/smoke.py > docs/evidencias/http.json
# Para outra porta:
# BASE_URL=http://localhost:8081 python3 scripts/smoke.py
```

O script usa apenas a biblioteca padrão do Python. Gera credenciais temporárias em memória e imprime somente status/rotas e respostas públicas selecionadas; nenhuma credencial ou token é gravado. IDs e datas variam a cada execução. Não use logs HTTP que capturem cabeçalhos ou corpos de autenticação.

O roteiro cobre:

| Área | Evidência/assertiva |
|---|---|
| Usuários | Criar, consultar perfil próprio em `/usuarios/me`, alterar e excluir conta sem vínculos; negar diretório geral com 403; ocultar email alheio; 400 para nome vazio, 403 para edição de outro titular, 409 por vínculos e 401 com token de conta excluída |
| Categorias | CRUD, filtro, unicidade sem distinção de caixa, nome obrigatório e restrição de exclusão quando usada por livro |
| Livros | CRUD, filtros combinados, ordenação, paginação e restrições de dono/reserva |
| Propostas | Criar, consultar, substituir mensagem/composição, filtrar status/participação, excluir logicamente, omitir excluída, manter versão anterior após composição inválida e bloquear edição por destinatário |
| Troca | Aceitar, reservar, impedir edição do livro reservado, concluir, transferir propriedade e liberar disponibilidade |
| Avaliações | Criar, consultar, filtrar proposta/avaliado, atualizar, validar nota, excluir logicamente, retirar de agregados e impedir nova avaliação do mesmo participante |
| HTTP | Verificar 201 com Location individual, 200, 204 sem corpo, 400, 401, 403, 404 e 409 |

A suíte automatizada amplia esse roteiro com concorrência, validação de campos e limites, inexistência em cada CRUD, autorização, filtros literais, desempate por ID, migração com histórico, equivalência do SQL manual e 500 com mensagem pública genérica/registro da exceção no servidor. Consulte os métodos de teste em `ApiIntegrationTest`, `PropostaServiceTest` e `ApiErrorsTest`.

A saída do roteiro é emitida somente após todas as assertivas passarem. Os registros históricos demonstrativos permanecem no banco utilizado; o script não limpa bancos preexistentes. Os testes Maven usam seus próprios containers descartáveis.
