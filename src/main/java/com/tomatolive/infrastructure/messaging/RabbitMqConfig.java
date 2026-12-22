package com.tomatolive.infrastructure.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMqConfig {

  public static final String DISPATCH_EXCHANGE = "tomato.dispatch.exchange";
  public static final String DISPATCH_QUEUE = "tomato.dispatch.queue";
  public static final String DISPATCH_ROUTING_KEY = "dispatch.order.ready";

  public static final String DISPATCH_DLX = "tomato.dispatch.dlx";
  public static final String DISPATCH_DLQ = "tomato.dispatch.dlq";
  public static final String DISPATCH_DLQ_ROUTING_KEY = "dispatch.order.dead";

  @Bean
  public DirectExchange dispatchExchange() {
    return new DirectExchange(DISPATCH_EXCHANGE, true, false);
  }

  @Bean
  public DirectExchange dispatchDeadLetterExchange() {
    return new DirectExchange(DISPATCH_DLX, true, false);
  }

  @Bean
  public Queue dispatchQueue() {
    return QueueBuilder.durable(DISPATCH_QUEUE)
        .withArgument("x-dead-letter-exchange", DISPATCH_DLX)
        .withArgument("x-dead-letter-routing-key", DISPATCH_DLQ_ROUTING_KEY)
        .build();
  }

  @Bean
  public Queue dispatchDeadLetterQueue() {
    return QueueBuilder.durable(DISPATCH_DLQ).build();
  }

  @Bean
  public Binding dispatchBinding(Queue dispatchQueue, DirectExchange dispatchExchange) {
    return BindingBuilder.bind(dispatchQueue).to(dispatchExchange).with(DISPATCH_ROUTING_KEY);
  }

  @Bean
  public Binding dispatchDlqBinding(
      Queue dispatchDeadLetterQueue, DirectExchange dispatchDeadLetterExchange) {
    return BindingBuilder.bind(dispatchDeadLetterQueue)
        .to(dispatchDeadLetterExchange)
        .with(DISPATCH_DLQ_ROUTING_KEY);
  }

  @Bean
  public MessageConverter jacksonMessageConverter() {
    return new Jackson2JsonMessageConverter();
  }
}
