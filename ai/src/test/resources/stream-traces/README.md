# Stream trace fixtures

Each directory contains two files:

- `events.jsonl`: One serialized `SseEvent` per line, recorded in the Provider after the HTTP client completes SSE framing.
  before decoding. Do not log Authorization and other request headers.
- `expected.json`: Stable semantic snapshot after processing of `StreamChunkDecoder` and `StreamChunkHandler` is completed.
  Volatile fields such as timestamps and random message IDs do not enter the snapshot.

When adding or updating a track, the `id`, `event` and `data` returned by the Provider should be retained and reviewed manually before submission for the first time.
`expected.json`. Regular unit tests only play back these files offline and do not access the network.

After recording a new track, you can run the following command in the `ai` module directory to regenerate the semantic snapshot:

```bash
UPDATE_STREAM_TRACE_SNAPSHOTS=true ../gradlew testDebugUnitTest \
  --tests me.rerere.ai.provider.stream.StreamTraceReplayTest
```

The snapshot retains the tool call ID, complete metadata, thought text, tool name and parameters, and token usage. Image data is retained in
`events.jsonl`, the snapshot only records the MIME type, decoded bytes and SHA-256 to avoid repeatedly storing large segments of Base64.

Not modified.
