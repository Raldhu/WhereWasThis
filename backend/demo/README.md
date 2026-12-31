# The online demo

A small, read-only WhereWasThis that fits a free web server: three public-domain recordings, already transcribed and
indexed, with the same search code as the full backend. It has a web page, and the Android app and the
[MCP server](../../mcp/README.md) can connect to it too.

| | Your own server | This demo |
|---|---|---|
| Recordings | Yours | Three samples |
| Adding and deleting | Yes | No (answers 403) |
| Search | 100+ languages | English |
| Ask | Answers from a local LLM | Shows the best moments, without an answer |
| Memory | About 2 GB, plus the LLM | About 200 MB |
| Time for a search | About a second | About 5 seconds on Render's free plan (measured with the same limits on a laptop) |

## Put it online with Render

1. Push this repository to GitHub.
2. In the [Render dashboard](https://dashboard.render.com), choose **New > Blueprint** and pick the repository. Render reads
   [render.yaml](../../render.yaml); there is nothing to fill in.
3. Click **Apply** and wait for the first build. The address is on the service's page.

A push to `main` that changes the backend or the demo updates it.

**On the free plan it sleeps** after 15 minutes without visitors, and the next one waits while it starts: usually about a minute, sometimes a few. Nothing is lost,
because the recordings and their index are part of the image.

## Connect to it

- **Browser:** open the address.
- **Android app:** open **Server settings** and enter the address, starting with `https://`.
- **AI assistant:** set `WHEREWASTHIS_URL` to the address, as described in the [MCP server's guide](../../mcp/README.md).

## Run it on your computer

```bash
cd backend
docker build -f demo/Dockerfile -t wherewasthis-demo .
docker run --rm -p 8000:8000 wherewasthis-demo   # http://localhost:8000
```

## How it fits in 512 MB

- PyTorch is replaced by ONNX Runtime with two 21 MB models: `all-MiniLM-L6-v2` for embeddings and
  `ms-marco-MiniLM-L6-v2` for reranking ([app/onnx_models.py](../app/onnx_models.py)).
- Whisper isn't needed, because the transcripts are in [transcripts/](transcripts). They were made with the same `small` model.
- Postgres runs in the same container with small buffers. Its data is loaded while the image is built.
- The vectors of all sentences are made in advance, and only 10 passages are reranked. On a tenth of a processor, that cut a
  search from over 20 seconds to about 5.
- One search runs at a time; others wait.

## Change the recordings

Run this where the full backend is installed, then edit [recordings.json](recordings.json):

```bash
cd backend
.venv/bin/python -m demo.transcribe path/to/file.mp3 short-name
```

Use only recordings that you may publish.

## Where the recordings come from

| Recording | Source | Rights |
|---|---|---|
| We choose to go to the Moon, 12 September 1962 | [John F. Kennedy Library, through Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Jfk_rice_university_we_choose_to_go_to_the_moon.ogg) | Public domain |
| The Chemical History of a Candle, Lecture 1, by Michael Faraday | [LibriVox](https://librivox.org/the-chemical-history-of-a-candle-by-michael-faraday/) | Public domain |
| A Scandal in Bohemia, Part 1, by Arthur Conan Doyle | [LibriVox](https://librivox.org/the-adventures-of-sherlock-holmes-by-sir-arthur-conan-doyle/) | Public domain |
