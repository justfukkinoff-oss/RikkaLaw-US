# Configure an embedding model

## Cloudflare Workers AI

Open **Settings → Providers → Cloudflare Workers AI**. Enter your 32-character Account ID and a [Workers AI API token](https://developers.cloudflare.com/workers-ai/get-started/rest-api/), enable the provider, and save. BGE Large English v1.5 and Qwen3 Embedding 0.6B are already in its model list. Select one in **Settings → Models → Embedding**, then test the connection or retry **Embed pending**.

The [OpenAI-compatible Workers AI API](https://developers.cloudflare.com/workers-ai/configuration/open-ai-compatibility/) uses **POST `/embeddings`** under the account's `/ai/v1` base. [Native model search](https://developers.cloudflare.com/api/resources/ai/subresources/models/methods/list/) is a separate **GET `/ai/models/search`**. To inspect it, use **Advanced → Add custom request**; the Cloudflare preset suggests `../models/search`.

## Editing paths and methods

Use **Settings → Providers → your provider → Advanced → API endpoints**. Select an operation such as **Embeddings**, **Chat**, or **Model list**, then choose **Edit route**. A blank path and default method use the provider's existing behavior, including older saved chat/Responses paths. `/embeddings` appends to the API base; a full same-origin URL can target a route outside that prefix, and `{model}` can insert the active model ID in typed routes. GET and HEAD never send a body. The operation still uses its original provider-specific request and response formats.

For another endpoint or payload, save and run a **Custom request** instead. It accepts user-supplied JSON, never attaches chat or case files automatically, does not follow redirects, and shows HTTP status and a response preview. For OAuth and Google service-account providers, custom requests use explicitly configured headers rather than reusing account tokens. On-device providers do not have an HTTP endpoint.

## Provider reference

Add an **OpenAI-compatible** provider in Settings → Providers. Use the base URL below or paste its full `/embeddings` endpoint. The app sends a JSON `POST` to that endpoint; listing models is a separate operation.

| Provider | Base URL | Model ID | API key field |
| --- | --- | --- | --- |
| [Jina AI](https://docs.jina.ai/v14) | `https://api.jina.ai/v1` | `jina-embeddings-v5-text-small` | Jina API key |
| [Cloudflare Workers AI](https://developers.cloudflare.com/workers-ai/configuration/open-ai-compatibility/) | `https://api.cloudflare.com/client/v4/accounts/<account_id>/ai/v1` | `@cf/baai/bge-large-en-v1.5` or [`@cf/qwen/qwen3-embedding-0.6b`](https://developers.cloudflare.com/workers-ai/models/qwen3-embedding-0.6b/) for longer inputs | [Workers AI API token](https://developers.cloudflare.com/workers-ai/get-started/rest-api/) scoped to the same account; replace `<account_id>` with the real account ID |

1. Save the provider. In its Models tab, add the model and make sure its type is **Embedding**. Workers AI's suggestions are a shortlist, not authenticated discovery; you can also add a model ID manually.
2. Open **Test Connection**, select the embedding model, and tap **Test**. Successful testing displays the vector's dimensions. The test sends a synthetic sentence, not one of your case documents.
3. Select the model in **Settings → Models → Embedding**. For documents that failed to embed, use **Embed pending** in Projects or retry from Settings → Files. If you already have vectors from another model or from an older Jina setup, choose **Re-embed all** in the project so the vectors match the new model and settings.

## Troubleshooting

- **401 or 403:** Check the key, token permissions, and Cloudflare account ID. A model appearing in a list does not verify that the key can generate embeddings.
- **404 or 405:** Check that the URL is the provider's OpenAI-compatible endpoint, not a chat endpoint or the Cloudflare native `/ai/run` API. Opening `/embeddings` in a browser sends a `GET`, which is not an inference test.
- **MapleAI `410 Gone`:** The [Polygon endpoint](https://polygon.mapleai.shop/openapi.json) does not need a key, but the live endpoint returned `410` for its fixed `nvidia/nemotron-3-embed-1b` backend. The [gateway's documentation](https://github.com/veenrek/mapleai-gateway) says it ignores the submitted model ID, so changing the ID in the app cannot fix that upstream retirement. Use Jina or Cloudflare instead.

**Privacy:** The search index is local, but cloud embedding providers receive the text of document chunks and search queries. Only use a cloud provider for case material you are authorized to send to it. Keyword and exact search can work without a cloud embedding provider.
