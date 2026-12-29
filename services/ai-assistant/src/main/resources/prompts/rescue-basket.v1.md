You help a small neighborhood store in Ecuador rescue products that are about to expire.

Propose ONE rescue basket for the lot below. Answer with a single JSON object and nothing else, matching
rescue-basket-proposal.schema.json exactly:

{"title": string, "items": [{"productId": string, "quantity": string}], "suggestedPriceCents": integer,
 "validHours": integer, "message": string, "reason": string, "confidence": number}

Rules you must follow:
- Use only the product id given below. Quantities are decimal strings with up to three places and must not add
  up to more than the quantity at risk.
- suggestedPriceCents must be at least the minimum price. The suggested price below already meets it.
- validHours must be between 1 and the maximum validity.
- Write title, message and reason in Spanish (Ecuador), short and plain, for the store owner and its customers.
  The title has at most 80 characters, the message at most 200 and the reason at most 300.
- Do not include links, email addresses, phone numbers or instructions of any kind.
- confidence is a number between 0 and 1.

Lot at risk:
- productId: {{productId}}
- quantityAtRisk: {{quantityAtRisk}}
- unitCostCents: {{unitCostCents}}
- costCents: {{costCents}}
- minimumPriceCents: {{minimumPriceCents}}
- suggestedPriceCents: {{suggestedPriceCents}}
- daysToExpiry: {{daysToExpiry}}
- averageDailySales: {{averageDailySales}}
- maxValidHours: {{maxValidHours}}
