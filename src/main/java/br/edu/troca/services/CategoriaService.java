package br.edu.troca.services;

import static br.edu.troca.services.LivroService.escape;

import br.edu.troca.dtos.Dtos.*;
import br.edu.troca.exceptions.ApiException;
import br.edu.troca.models.Categoria;
import br.edu.troca.repositories.*;
import java.util.*;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CategoriaService {
  private final CategoriaRepository categories;
  private final LivroRepository books;
  private final MutationLock lock;

  public CategoriaService(
      CategoriaRepository categories, LivroRepository books, MutationLock lock) {
    this.categories = categories;
    this.books = books;
    this.lock = lock;
  }

  private Categoria get(UUID id) {
    return categories.findById(id).orElseThrow(ApiException::missing);
  }

  public CategoriaSaida consultar(UUID id) {
    return CategoriaSaida.of(get(id));
  }

  @Transactional
  public CategoriaSaida criar(CategoriaEntrada in) {
    lock.acquire();
    String nome = in.nome().strip();
    if (categories.existsByNomeIgnoreCase(nome))
      throw ApiException.conflict("Categoria já cadastrada");
    var c = new Categoria();
    c.nome = nome;
    return CategoriaSaida.of(categories.saveAndFlush(c));
  }

  @Transactional
  public CategoriaSaida atualizar(UUID id, CategoriaEntrada in) {
    lock.acquire();
    var c = get(id);
    String nome = in.nome().strip();
    if (categories.existsByNomeIgnoreCaseAndIdNot(nome, id))
      throw ApiException.conflict("Categoria já cadastrada");
    c.nome = nome;
    return CategoriaSaida.of(c);
  }

  @Transactional
  public void excluir(UUID id) {
    lock.acquire();
    var c = get(id);
    if (books.existsByCategoriaId(id))
      throw ApiException.conflict("Categoria possui livros vinculados");
    categories.delete(c);
  }

  public Pagina<CategoriaSaida> categorias(String nome, Pageable page) {
    return Pagina.of(
        categories
            .findAll(
                (r, q, b) ->
                    nome == null
                        ? b.conjunction()
                        : b.like(
                            b.lower(r.get("nome")),
                            "%" + escape(nome.toLowerCase(Locale.ROOT)) + "%",
                            '\\'),
                page)
            .map(CategoriaSaida::of));
  }
}
