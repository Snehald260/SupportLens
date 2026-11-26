# Webhook delivery recovery

This fictional guide is sample data for SupportLens.

## Failed deliveries

Open Integrations > Webhooks > Delivery log and inspect the response code.
A 401 response means the endpoint rejected authentication. Rotate the signing
secret in both the destination service and the webhook configuration.
A 429 response means the destination is rate limiting requests. Wait for the
Retry-After interval before replaying the event. A 5xx response indicates an
unhealthy destination: restore the endpoint before retrying delivery.

## Replay and duplicate protection

After fixing the endpoint, select the failed event and choose Replay once.
The destination must deduplicate using the event ID because delivery is at least once.
Do not replay a successful event just because the dashboard refreshed slowly.
Automatic retries stop after six attempts over 24 hours. Events older than seven
days cannot be replayed; escalate to the Integrations team with the event ID.
