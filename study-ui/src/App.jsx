import { useEffect, useRef, useState } from 'react'

const SUGGESTIONS = [
  'When does the library close?',
  'How many books can I borrow?',
  'When did the French Revolution begin?',
]

export default function App() {
  const [documents, setDocuments] = useState([])
  const [messages, setMessages] = useState([])
  const [question, setQuestion] = useState('')
  const [loading, setLoading] = useState(false)
  const [dragging, setDragging] = useState(false)
  const [notice, setNotice] = useState('')
  const bottom = useRef(null)
  const [conversationId] = useState(() => crypto.randomUUID())

  async function loadDocuments() {
    try {
      const res = await fetch('/api/documents')
      if (res.ok) setDocuments(await res.json())
    } catch {
      setNotice('Backend is not reachable')
    }
  }

  useEffect(() => { loadDocuments() }, [])
  useEffect(() => { bottom.current?.scrollIntoView({ behavior: 'smooth' }) }, [messages, loading])

  async function upload(files) {
    for (const file of files) {
      if (!/\.(txt|md|pdf|png|jpe?g)$/i.test(file.name)) {
        setNotice(`${file.name}: only text, PDF and image files`)
        continue
}
      const form = new FormData()
      form.append('file', file)
      setNotice(`Reading ${file.name}...`)
      try {
        const res = await fetch('/api/documents/upload', { method: 'POST', body: form })
        setNotice(res.ok ? `Added ${file.name}` : `Upload failed (${res.status})`)
      } catch {
        setNotice('Upload failed: is the backend running?')
      }
    }
    loadDocuments()
  }

  async function ask(text) {
  const q = text.trim()
  if (!q || loading) return
  setQuestion('')
  setMessages(m => [...m, { role: 'user', text: q }])
  setLoading(true)

  const add = message => setMessages(m => [...m, message])
  const update = change => setMessages(m => [...m.slice(0, -1), change(m[m.length - 1])])
  let started = false
  let sources = []

  try {
    const res = await fetch(`/api/ask/stream?${new URLSearchParams({ q, conversationId })}`)
    if (!res.ok) throw new Error(`The server returned error ${res.status}`)
    const reader = res.body.pipeThrough(new TextDecoderStream()).getReader()
    let buffer = ''

    while (true) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += value
      const lines = buffer.split('\n')
      buffer = lines.pop()                       // keep the unfinished line

      for (const line of lines) {
        if (!line.trim()) continue
        const data = JSON.parse(line)
        if (data.sources) {
          sources = data.sources
        } else if (!started) {
          started = true
          add({ role: 'bot', text: data.token, sources })
        } else {
          update(last => ({ ...last, text: last.text + data.token }))
        }
      }
    }
  } catch (error) {
    add({ role: 'bot', text: error.message, sources: [], failed: true })
  }
  setLoading(false)
}


  function drop(event) {
    event.preventDefault()
    setDragging(false)
    upload([...event.dataTransfer.files])
  }

  return (
    <div className="app">
      <aside>
        <h1><span className="logo">✦</span> Study Assistant</h1>

        <label
          className={dragging ? 'drop over' : 'drop'}
          onDragOver={e => { e.preventDefault(); setDragging(true) }}
          onDragLeave={() => setDragging(false)}
          onDrop={drop}
        >
          <b>Drop notes here</b>
          <span>or click to choose .txt / .md / .pdf or image</span>
          <input type="file" accept=".txt,.md,.pdf,.png,.jpg,.jpeg" multiple hidden
                    onChange={e => { upload([...e.target.files]); e.target.value = '' }} />
        </label>
        {notice && <p className="notice">{notice}</p>}

        <h2>Library · {documents.length}</h2>
        <ul>
          {[...documents].reverse().map(doc => (
            <li key={doc.id}>
              <span>{doc.title}</span>
              {doc.tags?.map(tag => <em key={tag}>{tag}</em>)}
            </li>
          ))}
        </ul>
      </aside>

      <main>
        <div className="chat">
          {messages.length === 0 && (
            <div className="hero">
              <h2>Ask your notes anything</h2>
              <p>Answers come from your own documents, with sources.</p>
              {SUGGESTIONS.map(s => <button key={s} onClick={() => ask(s)}>{s}</button>)}
            </div>
          )}

          {messages.map((m, i) => (
            <div key={i} className={`msg ${m.role} ${m.failed ? 'failed' : ''}`}>
              <p>{m.text}</p>
              {m.sources?.length > 0 && (
                <details>
                  <summary>{m.sources.length} source{m.sources.length > 1 ? 's' : ''}</summary>
                  {m.sources.map((s, j) => (
                    <div key={j} className="source">
                      <div className="bar"><i style={{ width: `${s.score * 100}%` }} /></div>
                      <small>score {s.score.toFixed(2)}</small>
                      <p>{s.text}</p>
                    </div>
                  ))}
                </details>
              )}
              {m.role === 'bot' && !m.failed && (
                <button className="copy" onClick={() => navigator.clipboard.writeText(m.text)}>Copy</button>
              )}
            </div>
          ))}

          {loading && messages.at(-1)?.role === 'user' && <div className="msg bot typing"><span /><span /><span /></div>}
          <div ref={bottom} />
        </div>

        <form onSubmit={e => { e.preventDefault(); ask(question) }}>
          <input value={question} onChange={e => setQuestion(e.target.value)}
                 placeholder="Ask a question..." autoFocus />
          <button disabled={loading || !question.trim()}>Send ↑</button>
        </form>
      </main>
    </div>
  )
}