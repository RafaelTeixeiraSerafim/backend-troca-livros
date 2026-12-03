package br.edu.troca.services;

import br.edu.troca.dtos.Dtos.*;
import br.edu.troca.exceptions.ApiException;
import br.edu.troca.models.*;
import br.edu.troca.repositories.*;
import java.util.*;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PropostaService {
  private final PropostaRepository proposals;
  private final PropostaLivroRepository links;
  private final LivroRepository books;
  private final UsuarioService users;
  private final MutationLock lock;

  public PropostaService(
      PropostaRepository p,
      PropostaLivroRepository l,
      LivroRepository i,
      UsuarioService u,
      MutationLock m) {
    proposals = p;
    links = l;
    books = i;
    users = u;
    lock = m;
  }

  public Proposta get(UUID id) {
    return proposals.findById(id).filter(p -> !p.excluida).orElseThrow(ApiException::missing);
  }

  public void participant(Proposta p, UUID user) {
    if (!p.proponente.id.equals(user) && !p.destinatario.id.equals(user))
      throw ApiException.forbidden();
  }

  private PropostaSaida output(Proposta p) {
    return new PropostaSaida(
        p.id,
        p.proponente.id,
        p.destinatario.id,
        p.mensagem,
        p.status,
        p.criadoEm,
        links.findByPropostaIdOrderById(p.id).stream()
            .map(l -> new LivroPropostaSaida(l.livro.id, l.lado))
            .toList());
  }

  public PropostaSaida consultar(UUID user, UUID id) {
    var p = get(id);
    participant(p, user);
    return output(p);
  }

  @Transactional
  public PropostaSaida criar(UUID user, PropostaEntrada in) {
    lock.acquire();
    var p = new Proposta();
    p.proponente = users.get(user);
    p.mensagem = in.mensagem();
    var composition = validarComposicao(p, in.livros());
    proposals.save(p);
    links.saveAll(composition);
    return output(p);
  }

  private List<PropostaLivro> validarComposicao(Proposta p, List<LivroPropostaEntrada> entries) {
    var ids = new HashSet<UUID>();
    var lados = EnumSet.noneOf(Lado.class);
    for (var entry : entries) {
      if (!ids.add(entry.livroId())) throw ApiException.conflict("Livro repetido");
      lados.add(entry.lado());
    }
    if (lados.size() != 2)
      throw ApiException.conflict("Informe pelo menos um livro oferecido e um solicitado");
    var locked = books.lockAll(ids);
    if (locked.size() != ids.size()) throw ApiException.missing();
    var map = new HashMap<UUID, Livro>();
    locked.forEach(i -> map.put(i.id, i));
    if (p.destinatario == null) {
      var recipients = new HashSet<Usuario>();
      for (var entry : entries)
        if (entry.lado() == Lado.SOLICITADO) recipients.add(map.get(entry.livroId()).dono);
      if (recipients.size() != 1)
        throw ApiException.conflict("Livros solicitados devem pertencer ao mesmo destinatário");
      p.destinatario = recipients.iterator().next();
      if (p.proponente.id.equals(p.destinatario.id))
        throw ApiException.conflict("Participantes devem ser distintos");
    }
    var composition = new ArrayList<PropostaLivro>();
    for (var entry : entries) {
      var livro = map.get(entry.livroId());
      validate(p, livro, entry.lado());
      var link = new PropostaLivro();
      link.proposta = p;
      link.livro = livro;
      link.lado = entry.lado();
      composition.add(link);
    }
    return composition;
  }

  private void editable(Proposta p, UUID user) {
    if (!p.proponente.id.equals(user)) throw ApiException.forbidden();
    require(p, Status.PENDENTE);
  }

  @Transactional
  public PropostaSaida atualizar(UUID user, UUID id, PropostaAtualizacao in) {
    lock.acquire();
    var p = get(id);
    editable(p, user);
    var composition = validarComposicao(p, in.livros());
    // Validate every entry before replacing any association. Flush deletes before inserts,
    // including when an unchanged book is present in the replacement.
    links.deleteByPropostaId(id);
    links.flush();
    p.mensagem = in.mensagem();
    links.saveAll(composition);
    return output(p);
  }

  @Transactional
  public void excluir(UUID user, UUID id) {
    lock.acquire();
    var p = get(id);
    editable(p, user);
    p.status = Status.CANCELADA;
    p.excluida = true;
  }

  private void validate(Proposta p, Livro livro, Lado lado) {
    if (!livro.disponivel) throw ApiException.conflict("Livro indisponível");
    var owner = lado == Lado.OFERECIDO ? p.proponente.id : p.destinatario.id;
    if (!livro.dono.id.equals(owner))
      throw ApiException.conflict("Proprietário do livro incompatível com o lado informado");
  }

  private void require(Proposta p, Status status) {
    if (p.status != status) throw ApiException.conflict("Estado incompatível: " + p.status);
  }

  @Transactional
  public PropostaSaida transicionar(UUID user, UUID id, Status target) {
    if (target == null || target == Status.PENDENTE)
      throw ApiException.conflict("Transição não permitida");
    lock.acquire();
    var p = get(id);
    participant(p, user);
    if (target == Status.ACEITA || target == Status.RECUSADA) {
      if (!p.destinatario.id.equals(user)) throw ApiException.forbidden();
    }
    if (target == Status.CANCELADA && !p.proponente.id.equals(user)) throw ApiException.forbidden();
    require(p, target == Status.CONCLUIDA ? Status.ACEITA : Status.PENDENTE);
    var entries = links.findByPropostaIdOrderById(id);
    if (target == Status.ACEITA || target == Status.CONCLUIDA) {
      var ids = entries.stream().map(l -> l.livro.id).toList();
      books.lockAll(ids);
      if (target == Status.ACEITA) {
        for (var entry : entries) validate(p, entry.livro, entry.lado);
        for (var other : links.pendentes(ids))
          if (!other.id.equals(p.id)) other.status = Status.CANCELADA;
        for (var entry : entries) entry.livro.disponivel = false;
      } else {
        for (var entry : entries) {
          entry.livro.dono = entry.lado == Lado.OFERECIDO ? p.destinatario : p.proponente;
          entry.livro.disponivel = true;
        }
      }
    }
    p.status = target;
    return output(p);
  }

  public Pagina<PropostaSaida> listar(
      UUID user, Status status, Participacao participacao, Pageable page) {
    return Pagina.of(
        proposals
            .findAll(
                (r, q, b) -> {
                  var sent = b.equal(r.get("proponente").get("id"), user);
                  var received = b.equal(r.get("destinatario").get("id"), user);
                  var participant =
                      participacao == null
                          ? b.or(sent, received)
                          : (participacao == Participacao.ENVIADAS ? sent : received);
                  return b.and(
                      b.isFalse(r.get("excluida")),
                      participant,
                      status == null ? b.conjunction() : b.equal(r.get("status"), status));
                },
                page)
            .map(this::output));
  }
}
