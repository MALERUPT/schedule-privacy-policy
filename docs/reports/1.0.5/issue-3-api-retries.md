# Fix report: retries for transient API failures

## Error

Temporary connection failures could end a load after a single request.

## Fix

All repository API requests now make up to five attempts. Network/JSON failures and HTTP 408, 429, and 5xx are retried with 0.5, 1, 2, and 4 second delays. Successful requests stop immediately; offline mode makes no network request; non-retryable 4xx responses are returned without repeating them. Existing local-cache fallback remains active.

