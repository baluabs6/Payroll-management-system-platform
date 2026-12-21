# Events

payroll-service publishes payslip events to the Kafka topic `payroll.payslip.generated` through a transactional
outbox: the event row is written in the same database transaction as the payslip change, and `OutboxRelay`
sends it afterwards. Delivery is at-least-once, so consumers must tolerate a repeat.

| `eventType` | Sent when | Notes |
|---|---|---|
| `payslip.approved` | A run is approved | One per payslip. Nothing is published for drafts. |
| `payslip.revised` | A payslip is revised, or a full and final settlement replaces one | `previousNetPay` holds the earlier net pay. |
| `payslip.reversed` | A payslip is reversed | |

Payload (JSON): `eventType`, `employeeCode`, `employeeName`, `email`, `payPeriod`, `netPay`, `revision`, `previousNetPay`.

notification-service consumes the topic (3 attempts with backoff, then the dead-letter topic) and can send an e-mail
and HMAC-SHA256 signed webhooks (`X-Event-Type` header). Replaying the dead-letter topic is a manual step.
