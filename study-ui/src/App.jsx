import { useEffect, useRef, useState } from 'react'

const SUGGESTIONS = [
  'When does the library close?',
  'How many books can I borrow?',
  'When did the French Revolution begin?',
]

function api(url, options = {}) {
  const token = document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/)?.[1] ?? ''
  return fetch(url, {
    ...options,
    headers: { ...options.headers, 'X-XSRF-TOKEN': decodeURIComponent(token) },
  })
}

// Spring ends the session on restart or timeout: go back to the login screen
function checkSession(res) {
  if (res.status === 401) window.dispatchEvent(new Event('session-expired'))
  return res
}

export default function App() {
  const [user, setUser] = useState(undefined)          // undefined = still checking

  async function refresh() {
    try {
      const res = await fetch('/api/me')               // also sets the CSRF cookie
      setUser(res.ok ? (await res.json()).username : null)
    } catch {
      setUser(null)
    }
  }

  useEffect(() => {
    refresh()
    window.addEventListener('session-expired', refresh)
    return () => window.removeEventListener('session-expired', refresh)
  }, [])

  async function logout() {
    await api('/api/logout', { method: 'POST' })
    refresh()
  }

  if (user === undefined) return null
  if (user === null) return <Login onDone={refresh} />
  return <Chat key={user} user={user} onLogout={logout} />
}

function Login({ onDone }) {
  const [mode, setMode] = useState('login')
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function submit(event) {
    event.preventDefault()
    setError('')
    setBusy(true)
    try {
      if (mode === 'register') {
        const res = await api('/api/register', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ username, password }),
        })
        if (res.status === 409) throw new Error('That username is already taken')
        if (!res.ok) throw new Error('Use a username and at least 8 characters')
      }
      const res = await api('/api/login', {
        method: 'POST',
        body: new URLSearchParams({ username, password }),
      })
      if (!res.ok) throw new Error(res.status === 401 ? 'Wrong username or password' : `Error ${res.status}`)
      await onDone()
    } catch (e) {
      setError(e.message)
    }
    setBusy(false)
  }

  return (
    <div className="auth">
      <form className="card" onSubmit={submit}>
        <h1><span className="logo">✦</span> Study Assistant</h1>
        <p>{mode === 'login' ? 'Welcome back' : 'Create your account'}</p>
        <input placeholder="Username" autoComplete="username" required autoFocus
               value={username} onChange={e => setUsername(e.target.value)} />
        <input placeholder="Password" type="password" required minLength={8}
               autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
               value={password} onChange={e => setPassword(e.target.value)} />
        {error && <p className="error">{error}</p>}
        <button className="primary" disabled={busy}>{mode === 'login' ? 'Log in' : 'Sign up'}</button>
        <button type="button" className="link"
                onClick={() => { setMode(mode === 'login' ? 'register' : 'login'); setError('') }}>
          {mode === 'login' ? 'New here? Create an account' : 'I already have an account'}
        </button>
      </form>
    </div>
  )
}

function Chat({ user, onLogout }) {
  const [conversationId] = useState(() => {
    const key = `conversationId:${user}`
    const id = localStorage.getItem(key) ?? crypto.randomUUID()
    localStorage.setItem(key, id)
    return id
  })
  const [documents, setDocuments] = useState([])
  const [messages, setMessages] = useState([])
  const [question, setQuestion] = useState('')
  const [loading, setLoading] = useState(false)
  const [dragging, setDragging] = useState(false)
  const [notice, setNotice] = useState('')
  const bottom = useRef(null)
  const [selected, setSelected] = useState([])
  const [cards, setCards] = useState(null)
  const [making, setMaking] = useState(false)

  const toggle = id =>
    setSelected(ids => ids.includes(id) ? ids.filter(x => x !== id) : [...ids, id])

  const [summarising, setSummarising] = useState(false)
  const allSelected = documents.length > 0 && selected.length === documents.length
  const [uploading, setUploading] = useState(false)
  const busy = loading || summarising || making || uploading   // one task at a time

  async function summarise() {
    const doc = documents.find(d => d.id === selected[0])
    setSummarising(true)
    setNotice(`Summarising ${doc.title}, large files take a while...`)
    try {
      const res = checkSession(await api(`/api/documents/${doc.id}/summary`, { method: 'POST' }))
      if (!res.ok) throw new Error(`Could not summarise (${res.status})`)
      const { summary } = await res.json()
      setMessages(m => [...m, { role: 'bot', text: `Summary of ${doc.title}\n\n${summary}`, sources: [] }])
      setNotice('')
    } catch (error) {
      setNotice(error.message)
    }
    setSummarising(false)
  }

  async function createQuiz() {
    setMaking(true)
    setNotice('Writing questions, this can take a minute...')
    try {
      const res = checkSession(await api('/api/quiz', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ documentIds: selected, count: 5 }),
      }))
      if (!res.ok) throw new Error(`Could not create a quiz (${res.status})`)
      setCards(await res.json())
      setNotice('')
    } catch (error) {
      setNotice(error.message)
    }
    setMaking(false)
  }

  async function loadDocuments() {
    try {
      const res = checkSession(await fetch('/api/documents'))
      if (res.ok) setDocuments(await res.json())
    } catch {
      setNotice('Backend is not reachable')
    }
  }

  useEffect(() => { loadDocuments() }, [])
  useEffect(() => { bottom.current?.scrollIntoView({ behavior: 'smooth' }) }, [messages, loading])

  async function upload(files) {
    if (busy || !files.length) return
    setUploading(true)
    for (const file of files) {
      if (!/\.(txt|md|pdf|png|jpe?g)$/i.test(file.name)) {
        setNotice(`${file.name}: only text, PDF and image files`)
        continue
      }
      const form = new FormData()
      form.append('file', file)
      setNotice(`Reading ${file.name}...`)
      try {
        const res = checkSession(await api('/api/documents/upload', { method: 'POST', body: form }))
        setNotice(res.ok ? `Added ${file.name}` : `Upload failed (${res.status})`)
      } catch {
        setNotice('Upload failed: is the backend running?')
      }
    }
    await loadDocuments()
    setUploading(false)
  }

  async function ask(text) {
    const q = text.trim()
    if (!q || busy) return
    setQuestion('')
    setMessages(m => [...m, { role: 'user', text: q }])
    setLoading(true)

    const add = message => setMessages(m => [...m, message])
    const update = change => setMessages(m => [...m.slice(0, -1), change(m[m.length - 1])])
    let started = false
    let sources = []

    try {
      const params = new URLSearchParams({ q, conversationId })
      selected.forEach(id => params.append('documentIds', id))   // none selected = all files
      const res = checkSession(await fetch(`/api/ask/stream?${params}`))
      if (!res.ok) throw new Error(`The server returned error ${res.status}`)
      const reader = res.body.pipeThrough(new TextDecoderStream()).getReader()
      let buffer = ''

      while (true) {
        const { value, done } = await reader.read()
        if (done) break
        buffer += value
        const lines = buffer.split('\n')
        buffer = lines.pop()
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
        <div className="who">
          <span>{user}</span>
          <button className="link" onClick={onLogout}>Log out</button>
        </div>

        <label
          className={`drop ${dragging ? 'over' : ''} ${busy ? 'off' : ''}`}
          onDragOver={e => { e.preventDefault(); setDragging(true) }}
          onDragLeave={() => setDragging(false)}
          onDrop={drop}
        >
          <b>Drop notes here</b>
          <span>or click to choose text, PDF or image</span>
          <input type="file" disabled={busy} accept=".txt,.md,.pdf,.png,.jpg,.jpeg" multiple hidden
                 onChange={e => { upload([...e.target.files]); e.target.value = '' }} />
        </label>
        {notice && <p className="notice">{notice}</p>}

        <h2>Library · {documents.length}</h2>
        {documents.length > 0 && (
          <label className="pick all">
            <input type="checkbox" disabled={busy} checked={allSelected}
                   onChange={() => setSelected(allSelected ? [] : documents.map(d => d.id))} />
            <span>Select all</span>
          </label>
        )}
        <ul>
          {[...documents].reverse().map(doc => (
            <li key={doc.id}>
              <label className="pick">
                <input type="checkbox" disabled={busy} checked={selected.includes(doc.id)} onChange={() => toggle(doc.id)} />
                <span>{doc.title}</span>
              </label>
              {doc.tags?.map(tag => <em key={tag}>{tag}</em>)}
            </li>
          ))}
        </ul>
        <button className="secondary wide" disabled={selected.length !== 1 || busy} onClick={summarise}>
          {summarising ? 'Summarising...' : 'Summarise file'}
        </button>
        {selected.length > 1 && <p className="hint">Select only one file to summarise.</p>}
        <button className="primary wide" disabled={!selected.length || busy} onClick={createQuiz}>
          {making ? 'Creating...' : `Create quiz (${selected.length})`}
        </button>
      </aside>

      <main>
        <div className="chat">
          {messages.length === 0 && (
            <div className="hero">
              <h2>Ask your notes anything</h2>
              <p>Answers come from your own documents, with sources.</p>
              {SUGGESTIONS.map(s => <button key={s} disabled={busy} onClick={() => ask(s)}>{s}</button>)}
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

        <p className="scope">
          Chatting with {selected.length ? `${selected.length} selected file${selected.length > 1 ? 's' : ''}` : 'all files'}
        </p>
        <form onSubmit={e => { e.preventDefault(); ask(question) }}>
          <input value={question} onChange={e => setQuestion(e.target.value)}
                 placeholder="Ask a question..." autoFocus />
          <button disabled={busy || !question.trim()}>Send ↑</button>
        </form>
      </main>
      {cards && <Quiz cards={cards} onClose={() => setCards(null)} />}
    </div>
  )
}

function Quiz({ cards, onClose }) {
  const [index, setIndex] = useState(0)
  const [show, setShow] = useState(false)
  const [known, setKnown] = useState(0)
  const card = cards[index]

  function next(knewIt) {
    if (knewIt) setKnown(k => k + 1)
    setShow(false)
    setIndex(i => i + 1)
  }

  return (
    <div className="overlay">
      <div className="quiz">
        <button className="link close" onClick={onClose}>Close ✕</button>
        {card ? (
          <>
            <small>Question {index + 1} of {cards.length} · {card.file}</small>
            <h3>{card.question}</h3>
            {show ? (
              <>
                <p className="answer">{card.answer}</p>
                <div className="row">
                  <button className="secondary" onClick={() => next(false)}>Need practice</button>
                  <button className="primary" onClick={() => next(true)}>I knew it</button>
                </div>
              </>
            ) : (
              <button className="primary" onClick={() => setShow(true)}>Show answer</button>
            )}
          </>
        ) : (
          <>
            <h3>Finished 🎉</h3>
            <p className="answer">You knew {known} of {cards.length}.</p>
            <button className="primary" onClick={() => { setIndex(0); setKnown(0) }}>Try again</button>
          </>
        )}
      </div>
    </div>
  )
}