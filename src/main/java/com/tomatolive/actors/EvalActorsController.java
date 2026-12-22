package com.tomatolive.actors;

import com.tomatolive.actors.EvalActorDtos.EvalActorsRequest;
import com.tomatolive.actors.EvalActorDtos.EvalActorsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/eval/actors")
@ConditionalOnProperty(name = "tomato.eval.enable-actors", havingValue = "true")
@Tag(name = "Evaluation")
public class EvalActorsController {

  private final EvalActorService evalActorService;

  public EvalActorsController(EvalActorService evalActorService) {
    this.evalActorService = evalActorService;
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Create persisted evaluation actors with valid JWTs (feature-flagged)",
      description = "Enabled only when ENABLE_EVAL_ACTORS=true.")
  public EvalActorsResponse createActors(@Valid @RequestBody EvalActorsRequest request) {
    return evalActorService.createActors(request);
  }
}
