# locale-tui

Android language file translation management TUI tool.

## Function

- 
- Translation table shows all languages
- AI automatically translates missing entries
- Dead entry detection and filtering
- Search filter
- Edit and delete entries

## shortcut key

| shortcut key | Function |
|--------|------|
| `Enter` | Select/Edit |
| `t` | Missing entries in AI translation |
| `d` | Toggle Dead Entry filtering |
| `m` | Toggle Missing filter |
| `/` | Focus search box |
| `Delete` | Delete entry |
| `s` | Save changes |
| `r` | Refresh data |
| `Escape` | Return/Cancel |
| `q` | quit |

## run

```bash
cd locale-tui
uv run python src/main.py
```

## Test AI connection

```bash
cd locale-tui
uv run python src/main.py test-connection
```

## Configuration

Edit `config.yml` to configure the module list, language list, and translation settings.

Configure the OpenAI API in the `.env` file:

```
OPENAI_API_KEY=your_api_key
OPENAI_BASE_URL=https://api.openai.com/v1
```
