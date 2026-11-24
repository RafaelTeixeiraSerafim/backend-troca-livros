#!/usr/bin/env python3
"""Roteiro HTTP reproduzível. A saída contém somente evidências públicas."""
import json
import os
import urllib.error
import urllib.request
import uuid

BASE = os.getenv("BASE_URL", "http://localhost:8080").rstrip("/")
PASSWORD = "teste-" + uuid.uuid4().hex
RUN = uuid.uuid4().hex[:12]
steps = []
samples = {}


def call(method, path, payload=None, token=None, expected=200):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None if payload is None else json.dumps(payload).encode()
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        response = urllib.request.urlopen(req, timeout=20)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        assert response.status == expected, (method, path, response.status, expected)
        location = response.headers.get("Location")
        if expected == 201:
            assert location, path
        content = response.read()
        result = json.loads(content) if content else None
        if expected == 201 and method == "POST" and path != "/auth/login":
            assert location == {
                "/usuarios": "/usuarios/",
                "/categorias": "/categorias/",
                "/livros": "/livros/",
                "/propostas": "/propostas/",
            }.get(path, "/avaliacoes/") + result["id"], location
        steps.append({"metodo": method, "rota": path, "status": response.status})
        if expected == 400 and "validacao" not in samples:
            samples["validacao"] = result
        if expected == 409 and "conflito" not in samples:
            samples["conflito"] = result
        return result


def user(name):
    email = f"{name.lower()}.{RUN}@universidade.edu"
    created = call("POST", "/usuarios",
                   {"nome": name, "email": email, "senha": PASSWORD}, expected=201)
    assert "senha" not in created
    login = call("POST", "/auth/login", {"email": email, "senha": PASSWORD})
    return created["id"], login["accessToken"]


ana, ta = user("Ana")
bruno, tb = user("Bruno")
avulso, tc = user("Avulso")
call("GET", "/usuarios", expected=401)
call("PUT", f"/usuarios/{ana}", {"nome": "Ana", "curso": RUN}, ta)
call("PUT", f"/usuarios/{bruno}", {"nome": "Bruno", "curso": RUN}, tb)
profile = call("GET", f"/usuarios/{ana}", token=tb)
assert set(profile) == {"id", "nome", "curso"}
call("GET", f"/usuarios/{ana}", token=ta)
call("PUT", f"/usuarios/{ana}", {"nome": "Outra"}, tb, 403)
call("PUT", f"/usuarios/{ana}", {"nome": " "}, ta, 400)
users = call("GET", f"/usuarios?nome=ANA&curso={RUN}&size=1&sort=nome,asc", token=tb)
assert users["totalElements"] == 1 and "email" not in users["content"][0]
samples["paginaUsuarios"] = users
call("DELETE", f"/usuarios/{avulso}", token=tc, expected=204)
call("GET", "/livros", token=tc, expected=401)
call("GET", f"/usuarios/{avulso}", token=ta, expected=404)

category = call("POST", "/categorias", {"nome": f"Ciências {RUN}"}, ta, 201)["id"]
call("GET", f"/categorias/{category}", token=tb)
call("PUT", f"/categorias/{category}", {"nome": f"Ciências revisadas {RUN}"}, tb)
call("POST", "/categorias", {"nome": f"CIÊNCIAS REVISADAS {RUN}"}, ta, 409)
call("POST", "/categorias", {"nome": ""}, ta, 400)
call("GET", f"/categorias?nome={RUN}&sort=nome,asc&size=1", token=ta)
temporary = call("POST", "/categorias", {"nome": f"Temporária {RUN}"}, ta, 201)["id"]
call("DELETE", f"/categorias/{temporary}", token=tb, expected=204)
call("GET", f"/categorias/{temporary}", token=ta, expected=404)


def book_input(title):
    return {"titulo": title, "autor": "Autor de demonstração",
            "condicao": "USADO", "categoriaId": category}


def book(title, token):
    return call("POST", "/livros", book_input(title), token, 201)["id"]


x, y = book("Cálculo I", ta), book("Álgebra Linear", tb)
z = book("Livro temporário", ta)
call("GET", f"/livros/{z}", token=ta)
call("PUT", f"/livros/{z}", book_input("Livro atualizado"), ta)
call("DELETE", f"/livros/{z}", token=tb, expected=403)
call("DELETE", f"/livros/{z}", token=ta, expected=204)
call("GET", f"/livros/{z}", token=ta, expected=404)
call("DELETE", f"/categorias/{category}", token=ta, expected=409)
call("DELETE", f"/usuarios/{ana}", token=ta, expected=409)
books = call("GET", f"/livros?categoriaId={category}&condicao=USADO&disponivel=true&donoId={ana}&titulo=c%C3%A1lc&sort=titulo,asc&size=1", token=ta)
assert books["totalElements"] == 1
samples["paginaLivros"] = books
call("GET", "/livros?size=101", token=ta, expected=400)


def composition(offered=x, requested=y):
    return [{"livroId": offered, "lado": "OFERECIDO"},
            {"livroId": requested, "lado": "SOLICITADO"}]


def proposal():
    return call("POST", "/propostas",
                {"destinatarioId": bruno, "livros": composition()}, ta, 201)["id"]


removed = proposal()
call("DELETE", f"/propostas/{removed}", token=tb, expected=403)
call("DELETE", f"/propostas/{removed}", token=ta, expected=204)
call("GET", f"/propostas/{removed}", token=ta, expected=404)
p = proposal()
replacement = {"mensagem": "Vamos trocar?", "livros": composition()}
call("PUT", f"/propostas/{p}", replacement, tb, 403)
current = call("PUT", f"/propostas/{p}", replacement, ta)
call("PUT", f"/propostas/{p}",
     {"mensagem": "Inválida", "livros": composition(x, x)}, ta, 409)
assert call("GET", f"/propostas/{p}", token=ta) == current
proposals = call("GET", "/propostas?status=PENDENTE&participacao=ENVIADAS&sort=criadoEm,asc&size=1", token=ta)
assert p in [entry["id"] for entry in proposals["content"]]
assert removed not in [entry["id"] for entry in proposals["content"]]
samples["paginaPropostas"] = proposals
call("GET", f"/usuarios/{ana}/propostas?participacao=ENVIADAS", token=ta)
accepted = call("PATCH", f"/propostas/{p}/aceitar", token=tb)
assert accepted["status"] == "ACEITA"
assert call("GET", f"/livros/{x}", token=ta)["disponivel"] is False
call("PUT", f"/livros/{x}", book_input("Reservado"), ta, 409)
completed = call("PATCH", f"/propostas/{p}/concluir", token=ta)
assert completed["status"] == "CONCLUIDA"
for book_id, owner in [(x, bruno), (y, ana)]:
    transferred = call("GET", f"/livros/{book_id}", token=ta)
    assert transferred["donoId"] == owner and transferred["disponivel"] is True

review = call("POST", f"/propostas/{p}/avaliacoes",
              {"nota": 5, "comentario": "Boa troca"}, ta, 201)
call("POST", f"/propostas/{p}/avaliacoes", {"nota": 4}, tb, 201)
r = review["id"]
call("GET", f"/avaliacoes/{r}", token=tb)
call("PUT", f"/avaliacoes/{r}", {"nota": 3}, tb, 403)
call("PUT", f"/avaliacoes/{r}", {"nota": 0}, ta, 400)
call("PUT", f"/avaliacoes/{r}", {"nota": 3, "comentario": "Atualizada"}, ta)
reviews = call("GET", f"/avaliacoes?propostaId={p}&avaliadoId={bruno}&sort=nota,desc&size=1", token=tb)
assert reviews["totalElements"] == 1 and reviews["content"][0]["nota"] == 3
samples["paginaAvaliacoes"] = reviews
received = call("GET", f"/usuarios/{bruno}/avaliacoes?size=1", token=ta)
assert received["media"] == 3 and received["quantidadeTotal"] == 1
call("DELETE", f"/avaliacoes/{r}", token=ta, expected=204)
call("GET", f"/avaliacoes/{r}", token=tb, expected=404)
call("POST", f"/propostas/{p}/avaliacoes", {"nota": 4}, ta, 409)
received = call("GET", f"/usuarios/{bruno}/avaliacoes", token=ta)
assert received["media"] is None and received["quantidadeTotal"] == 0
assert received["avaliacoes"]["totalElements"] == 0
assert call("GET", f"/avaliacoes?propostaId={p}&avaliadoId={bruno}", token=ta)["totalElements"] == 0
samples["agregadosAposExclusao"] = received

print(json.dumps({"resultado": "CRUD, filtros, validação e troca validados",
                  "requisicoes": steps, "exemplos": samples},
                 ensure_ascii=False, indent=2))
