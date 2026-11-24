# Modelo de dados

Nomes de tabelas e colunas do PostgreSQL após V3. IDs são UUID e horários são TIMESTAMPTZ. Toda entidade possui `id` e `criado_em`. Nenhuma FK elimina histórico em cascata.

```mermaid
erDiagram
    usuarios {
        UUID id PK
        varchar nome "100, obrigatório"
        varchar email UK "150, normalizado"
        varchar senha "100, hash BCrypt"
        varchar curso "100, opcional"
        timestamptz criado_em
    }
    categorias {
        UUID id PK
        varchar nome UK "60; lower(trim(nome))"
        timestamptz criado_em
    }
    livros {
        UUID id PK
        varchar titulo "120"
        varchar autor "150"
        varchar isbn "20, opcional"
        varchar descricao "1000, opcional"
        varchar condicao "NOVO | SEMINOVO | USADO"
        boolean disponivel
        UUID dono_id FK
        UUID categoria_id FK
        timestamptz criado_em
    }
    propostas {
        UUID id PK
        UUID proponente_id FK
        UUID destinatario_id FK
        varchar mensagem "300, opcional"
        varchar status "PENDENTE | ACEITA | RECUSADA | CANCELADA | CONCLUIDA"
        boolean excluida "default false"
        timestamptz criado_em
    }
    proposta_livros {
        UUID id PK
        UUID proposta_id FK "unique(proposta_id, livro_id)"
        UUID livro_id FK
        varchar lado "OFERECIDO | SOLICITADO"
        timestamptz criado_em
    }
    avaliacoes {
        UUID id PK
        UUID proposta_id FK "unique(proposta_id, avaliador_id)"
        UUID avaliador_id FK
        UUID avaliado_id FK
        integer nota "1 a 5"
        varchar comentario "300, opcional"
        boolean excluida "default false"
        timestamptz criado_em
    }
    usuarios ||--o{ livros : possui
    categorias ||--o{ livros : classifica
    usuarios ||--o{ propostas : proponente
    usuarios ||--o{ propostas : destinatario
    propostas ||--|{ proposta_livros : compoe
    livros ||--o{ proposta_livros : participa
    propostas ||--o{ avaliacoes : recebe
    usuarios ||--o{ avaliacoes : avaliador
    usuarios ||--o{ avaliacoes : avaliado
```

Cada proposta válida inclui de 2 a 100 livros, ao menos um por lado. Participantes distintos e pares únicos são protegidos pelo banco; a composição, propriedade e disponibilidade são validadas pelo service. A exclusão lógica mantém associações e restrições de unicidade.
