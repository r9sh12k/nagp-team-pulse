output "bus_name" {
  value = aws_cloudwatch_event_bus.this.name
}

output "bus_arn" {
  value = aws_cloudwatch_event_bus.this.arn
}

output "queue_arns" {
  description = "Consumer name -> queue ARN"
  value       = { for k, q in aws_sqs_queue.this : k => q.arn }
}

output "queue_names" {
  description = "Consumer name -> queue name (teampulse.events.queue of the services)"
  value       = { for k, q in aws_sqs_queue.this : k => q.name }
}

output "consumers" {
  description = "The decoded consumers section of routing.yaml"
  value       = local.consumers
}
