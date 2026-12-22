package com.tomatolive.support.service;

import java.util.Map;

/** Provider-independent adapter so external LLM providers can be swapped without changing tools. */
public interface AiSupportAdapter {

  String providerName();

  String composeAnswer(String question, Map<String, Object> groundedFacts);
}
