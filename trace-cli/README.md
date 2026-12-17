# trace-cli

Generate `ai` replayable `events.jsonl` using the real Provider's SSE response. The CLI only records SSE framed
`id`, `event`, `data`, and `retryMillis` will not log request headers or API Keys.

Supported Providers:

- `openai-responses`
- `openai-chat`
- `claude`
- `google-generateContent`
- `google-interactions`

## Install

```bash
cd trace-cli
bun install
cp .env.example .env
```

Fill in the key you need to use in `.env`:

```dotenv
OPENAI_API_KEY=...
ANTHROPIC_API_KEY=...
GEMINI_API_KEY=...
DEEPSEEK_API_KEY=...
```

`.env` has been excluded by subproject `.gitignore`. You can also use `apiKeyEnv` in a single trace
Specify other environment variable names.

## Generate trajectory

Directly edit the Provider, model and request body that need to be recorded in `traces.yml`.

View the case after configuration parsing:

```bash
bun run trace -- traces.yml --list
```

Check the actual request after desensitization, without accessing the network:

```bash
bun run trace -- traces.yml --case openai-responses-tool --dry-run
```

Generate one or all trajectories:

```bash
bun run trace -- traces.yml --case openai-responses-tool
bun run trace -- traces.yml
```

Existing files will not be overwritten by default. Use when confirming the need to re-record:

```bash
bun run trace -- traces.yml --case openai-responses-tool --force
```

The CLI first writes the temporary file, and then atomically replaces the target `events.jsonl` after the request and SSE parsing are all successful.

## YAML format

```yaml
version: 1
defaults:
  outputRoot: ../ai/src/test/resources/stream-traces/generated
  timeoutMs: 120000
  headers: {}

traces:
  - name: responses-tool
    provider: openai-responses
    model: gpt-5.6
    apiKeyEnv: OPENAI_API_KEY
    # Optional: Override the provider's default authentication method, for example OpenRouter Anthropic Messages uses Bearer.
    auth:
      header: Authorization
      scheme: Bearer
    baseUrl: https://api.openai.com/v1
    # The endpoint can be omitted, or it can be a path relative to baseUrl or a full URL.
    endpoint: /responses
    # output can be omitted; by default it is written to outputRoot/provider/name/events.jsonl.
    output: ../ai/src/test/resources/stream-traces/openai-responses/responses-tool/events.jsonl
    headers: {}
    timeoutMs: 120000
    body:
      store: false
      input:
        - role: user
          content: Call the weather tool for Paris.
      tools:
        - type: function
          name: weather
          description: Get weather for a city.
          parameters:
            type: object
            properties:
              city:
                type: string
            required: [city]
            additionalProperties: false
```

The CLI will automatically add the authentication header required by each Provider, and provide
Requesting forced setting of `stream: true`. `google-generateContent` use
`:streamGenerateContent?alt=sse`, whose model name is only used in URLs; `google-interactions` is used
`/interactions`, the model name will be written into the request body. Interactions also supports omitting `model`, directly in `body.agent`
Agent specified in .

After generation, you still need to manually create the corresponding `expected.json`, and then add the directory to `StreamTraceReplayTest`.
