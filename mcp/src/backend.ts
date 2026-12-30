/** The parts of the WhereWasThis HTTP API that the tools use. It only ever reads. */
import * as z from 'zod'

const Recording = z.object({
  id: z.number(),
  title: z.string(),
  duration_ms: z.number().nullable(),
  status: z.string(), // queued | transcribing | indexing | ready | failed
  error: z.string().nullable(),
  created_at: z.string(),
  progress: z.number().nullable(), // 0..1 while transcribing
})
export type Recording = z.infer<typeof Recording>

const Hit = z.object({
  media_id: z.number(),
  title: z.string(),
  start_ms: z.number(),
  end_ms: z.number(),
  text: z.string(), // the ~45 s passage around the match
  score: z.number(),
  match_ms: z.number(), // where to start playing
  snippet: z.string(), // the sentence that matched
})
export type Hit = z.infer<typeof Hit>

const Segment = z.object({ start_ms: z.number(), end_ms: z.number(), text: z.string() })
export type Segment = z.infer<typeof Segment>

/** Something went wrong that the assistant can explain to the user. */
export class BackendError extends Error {}

export class Backend {
  readonly url: string
  readonly #timeoutMs: number

  /** The first search after a start loads two models, so the default timeout is generous. */
  constructor(url: string, timeoutMs = 120_000) {
    this.url = url.replace(/\/+$/, '')
    this.#timeoutMs = timeoutMs
  }

  /** By meaning, best first. The backend leaves out everything it isn't confident about. */
  search(query: string, limit: number, recordingId?: number, signal?: AbortSignal): Promise<Hit[]> {
    return this.#search({ q: query, k: String(limit) }, recordingId, signal)
  }

  /** Passages that contain at least one of the words (English word forms). Scores are not on a 0 to 1 scale. */
  searchWords(query: string, limit: number, recordingId?: number, signal?: AbortSignal): Promise<Hit[]> {
    return this.#search({ q: query, k: String(limit), mode: 'keyword', rerank: 'false' }, recordingId, signal)
  }

  async #search(query: Record<string, string>, recordingId?: number, signal?: AbortSignal): Promise<Hit[]> {
    const params = new URLSearchParams(query)
    if (recordingId !== undefined) params.set('media_id', String(recordingId))
    return (await this.#get(`/search?${params}`, z.array(Hit), signal)) ?? []
  }

  async recordings(signal?: AbortSignal): Promise<Recording[]> {
    return (await this.#get('/media', z.array(Recording), signal)) ?? []
  }

  async recording(id: number, signal?: AbortSignal): Promise<Recording> {
    const found = await this.#get(`/media/${id}`, Recording, signal)
    if (!found) throw new BackendError(`There is no recording ${id}. Use list_recordings to see the IDs.`)
    return found
  }

  async transcript(id: number, signal?: AbortSignal): Promise<Segment[]> {
    return (await this.#get(`/media/${id}/transcript`, z.array(Segment), signal)) ?? []
  }

  /** Opens the recording in a browser, already at the right second. */
  playUrl(id: number, seconds: number): string {
    return `${this.url}/media/${id}/file#t=${seconds}`
  }

  /** Returns undefined for a 404. */
  async #get<T>(path: string, schema: z.ZodType<T>, signal?: AbortSignal): Promise<T | undefined> {
    const timeout = AbortSignal.timeout(this.#timeoutMs)
    let body: unknown
    try {
      const response = await fetch(this.url + path, { signal: signal ? AbortSignal.any([signal, timeout]) : timeout })
      if (response.status === 404) return undefined
      if (!response.ok) {
        throw new BackendError(
          `The WhereWasThis backend answered with error ${response.status}. Its log says why; a stopped database is a common cause.`,
        )
      }
      body = await response.json()
    } catch (error) {
      if (error instanceof BackendError || signal?.aborted) throw error
      if (timeout.aborted) {
        throw new BackendError(`The WhereWasThis backend at ${this.url} took longer than ${this.#timeoutMs / 1000} s to answer.`)
      }
      if (error instanceof SyntaxError) throw this.#notOurs()
      throw new BackendError(`Can't reach the WhereWasThis backend at ${this.url}. Start it with backend/start.sh, then try again.`)
    }
    const parsed = schema.safeParse(body)
    if (!parsed.success) throw this.#notOurs()
    return parsed.data
  }

  #notOurs() {
    return new BackendError(`The program at ${this.url} doesn't answer like WhereWasThis. Check WHEREWASTHIS_URL.`)
  }
}
