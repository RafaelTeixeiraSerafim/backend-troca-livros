package br.edu.troca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import br.edu.troca.exceptions.ApiErrors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;

@ExtendWith(OutputCaptureExtension.class)
class ApiErrorsTest {
  @RestController
  static class FailingController {
    @GetMapping("/failure")
    public void fail() {
      throw new IllegalStateException("detalhe-privado-do-servidor");
    }
  }

  @Test
  void unexpectedErrorsAreLoggedButNotDisclosed(CapturedOutput output) throws Exception {
    var mvc =
        MockMvcBuilders.standaloneSetup(new FailingController())
            .setControllerAdvice(new ApiErrors())
            .build();
    var response =
        mvc.perform(get("/failure"))
            .andExpect(status().isInternalServerError())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(jsonPath("$.code").value("ERRO_INTERNO"))
            .andExpect(jsonPath("$.detail").value("Erro interno no servidor"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(response).doesNotContain("detalhe-privado", "IllegalStateException");
    assertThat(output.getAll()).contains("Erro inesperado na API", "detalhe-privado-do-servidor");
  }
}
