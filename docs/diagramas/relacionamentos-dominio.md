# Relacionamentos e ciclo de vida

As classes JPA usam referências ManyToOne; a composição de PropostaLivro é gerenciada transacionalmente pelo PropostaService.

```mermaid
classDiagram
    Usuario "1" <-- "0..*" Livro : dono
    Categoria "1" <-- "0..*" Livro : categoria
    Usuario "1" <-- "0..*" Proposta : proponente
    Usuario "1" <-- "0..*" Proposta : destinatario
    Proposta "1" *-- "2..100" PropostaLivro : composição
    Livro "1" <-- "0..*" PropostaLivro : livro
    Proposta "1" <-- "0..2" Avaliacao : proposta concluída
    Usuario "1" <-- "0..*" Avaliacao : avaliador
    Usuario "1" <-- "0..*" Avaliacao : avaliado
    Livro --> Condicao
    Proposta --> Status
    PropostaLivro --> Lado
    class Condicao {
        <<enumeration>>
        NOVO
        SEMINOVO
        USADO
    }
    class Status {
        <<enumeration>>
        PENDENTE
        ACEITA
        RECUSADA
        CANCELADA
        CONCLUIDA
    }
    class Lado {
        <<enumeration>>
        OFERECIDO
        SOLICITADO
    }
```

```mermaid
stateDiagram-v2
    [*] --> PENDENTE : criar com livros dos dois lados
    PENDENTE --> PENDENTE : PUT do proponente substitui mensagem e composição
    PENDENTE --> ACEITA : destinatário aceita e reserva livros
    PENDENTE --> RECUSADA : destinatário recusa
    PENDENTE --> CANCELADA : proponente cancela ou outra proposta reserva livros
    PENDENTE --> Oculta : DELETE do proponente
    ACEITA --> CONCLUIDA : participante conclui e transfere livros
    state "CANCELADA e excluida=true" as Oculta
```

DELETE da proposta preserva PropostaLivro e oculta a composição junto da proposta. PATCH cancelar preserva sua visibilidade. Avaliações só nascem após CONCLUIDA, uma por avaliador; PUT muda nota/comentário e DELETE oculta sem liberar o par único. Usuários e categorias usam exclusão física restrita por vínculos. A API expõe DTOs e nunca as entidades JPA.
