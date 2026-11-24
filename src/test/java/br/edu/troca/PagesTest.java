package br.edu.troca;

import static org.assertj.core.api.Assertions.*;

import br.edu.troca.exceptions.ApiException;
import br.edu.troca.services.Pages;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PagesTest {
  @ParameterizedTest
  @CsvSource({"2147483647, 1, 2147483647", "1073741823, 2, 2147483646", "21474836, 100, 2147483600"})
  void acceptsOffsetsUpToJpaLimit(int page, int size, long offset) {
    assertThat(Pages.of(page, size, null, "nome,asc", "nome").getOffset()).isEqualTo(offset);
  }

  @ParameterizedTest
  @CsvSource({"1073741824, 2", "21474837, 100", "2147483647, 100"})
  void rejectsOffsetsAboveJpaLimitWithoutOverflow(int page, int size) {
    assertThatThrownBy(() -> Pages.of(page, size, null, "nome,asc", "nome"))
        .isInstanceOfSatisfying(
            ApiException.class,
            error -> {
              assertThat(error.status).isEqualTo(400);
              assertThat(error.code).isEqualTo("PAGINACAO_INVALIDA");
              assertThat(error.getMessage()).contains("page * size", "2147483647", "JPA");
            });
  }
}
