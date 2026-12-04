# ALI STORE — Smart Search 2.0

## Customer search suggestions

- `GET /api/v1/search/suggestions?q=<query>&limit=<1..12>`
- Suggestions are sourced from the live product, category, and brand catalog.
- Queries must contain 2–120 characters.
- Product matching uses catalog fields such as product name, SKU, brand, and category.
- The endpoint does not generate conversational answers or AI recommendations.

## Customer AI removal

- Customer-facing Ask Ali and AI Discovery have been removed from the application.
- No `/api/v1/ai/**` endpoint is available; the path is explicitly denied by Spring Security.
- The storefront continues to use ordinary catalog search and autocomplete.
