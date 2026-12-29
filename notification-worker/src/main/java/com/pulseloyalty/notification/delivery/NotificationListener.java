package com.pulseloyalty.notification.delivery;

import com.pulseloyalty.commons.messaging.NotificationTask;
import com.pulseloyalty.notification.messaging.QueueTopology;
import com.pulseloyalty.notification.messaging.TaskConsumer;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
class NotificationListener {

  private final TaskConsumer consumer;
  private final MessageRenderer renderer;
  private final NotificationGateway gateway;
  private final MeterRegistry meters;

  NotificationListener(
      TaskConsumer consumer,
      MessageRenderer renderer,
      NotificationGateway gateway,
      MeterRegistry meters) {
    this.consumer = consumer;
    this.renderer = renderer;
    this.gateway = gateway;
    this.meters = meters;
  }

  @RabbitListener(queues = QueueTopology.NOTIFICATIONS)
  void onMessage(Message message) {
    consumer.consume(message, NotificationTask.class, this::deliver);
  }

  private void deliver(NotificationTask task) {
    gateway.send(task.taskId(), task.channel(), task.recipient(), renderer.render(task));
    meters
        .counter(
            "notification.delivered",
            "channel",
            task.channel().name().toLowerCase(),
            "template",
            task.template().name().toLowerCase())
        .increment();
  }
}
