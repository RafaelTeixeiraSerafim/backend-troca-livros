package br.edu.troca;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;

@Configuration
public class OpenApiConfig {
  /** Documenta o JSON das respostas sem alterar a negociação HTTP dos controllers. */
  @Bean
  OpenApiCustomizer jsonSuccessResponses() {
    return api -> api.getPaths().values().forEach(path -> path.readOperations().forEach(operation ->
        operation.getResponses().forEach((status, response) -> {
          var content = response.getContent();
          if (status.startsWith("2") && content != null) {
            var inferred = content.remove(MediaType.ALL_VALUE);
            if (inferred != null) content.addMediaType(MediaType.APPLICATION_JSON_VALUE, inferred);
          }
        })));
  }
}
