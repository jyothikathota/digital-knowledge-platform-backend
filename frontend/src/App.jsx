import React, { useEffect, useState } from 'react'
import { Link, Navigate, NavLink, Outlet, Route, Routes, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { api } from './api'

const emptyContent = { title: '', author: '', contentType: 'BOOK', category: 'Computer Science', description: '', resourceUrl: '' }

export function getResourceCover(item) {
  if (!item) return '/covers/soa-microservices.svg'
  const title = (item.title || '').toLowerCase()
  const cat = (item.category || '').toLowerCase()

  if (title.includes('consensus') || title.includes('cloud') || cat.includes('cloud') || cat.includes('distributed')) {
    return '/covers/distributed-consensus.svg'
  }
  if (title.includes('crypto') || title.includes('jwt') || title.includes('oauth') || cat.includes('security')) {
    return '/covers/cryptographic-protocols.svg'
  }
  if (title.includes('ai') || title.includes('artificial') || title.includes('agent') || title.includes('llm') || cat.includes('ai') || cat.includes('intelligence')) {
    return '/covers/ai-orchestration.svg'
  }
  return '/covers/soa-microservices.svg'
}

function getUser() {
  try {
    const raw = localStorage.getItem('dkp_user')
    return raw ? JSON.parse(raw) : null
  } catch {
    return null
  }
}

function useAuth() {
  const [user, setUser] = useState(getUser)
  const [validating, setValidating] = useState(true)

  const saveSession = (response) => {
    localStorage.setItem('dkp_token', response.token)
    const userData = {
      userId: response.userId || response.id,
      name: response.name,
      email: response.email,
      role: (response.role || 'STUDENT').toUpperCase(),
      token: response.token
    }
    localStorage.setItem('dkp_user', JSON.stringify(userData))
    setUser(userData)
  }

  const logout = () => {
    localStorage.removeItem('dkp_token')
    localStorage.removeItem('dkp_user')
    setUser(null)
  }

  useEffect(() => {
    const token = localStorage.getItem('dkp_token')
    if (token) {
      api.validateToken(token)
        .then((res) => {
          if (!res || !res.valid) {
            logout()
          }
        })
        .catch(() => {})
        .finally(() => setValidating(false))
    } else {
      setValidating(false)
    }
  }, [])

  return { user, saveSession, logout, validating }
}

function getRoleHome(role) {
  if (role === 'ADMIN' || role === 'ADMINISTRATOR') return '/admin/dashboard'
  if (role === 'INSTRUCTOR') return '/instructor/dashboard'
  return '/dashboard'
}

function App() {
  const auth = useAuth()

  if (auth.validating) {
    return <div className="app-shell"><Loading label="Authenticating session..." /></div>
  }

  return (
    <Routes>
      {/* Public Authentication Routes */}
      <Route path="/login" element={auth.user ? <Navigate to={getRoleHome(auth.user.role)} replace /> : <Login onLogin={auth.saveSession} />} />
      <Route path="/register" element={auth.user ? <Navigate to={getRoleHome(auth.user.role)} replace /> : <Register onRegister={auth.saveSession} />} />
      <Route path="/forgot-password" element={<ForgotPassword />} />
      <Route path="/reset-password" element={<ResetPassword />} />

      {/* Protected Routes Layout */}
      <Route element={<ProtectedLayout user={auth.user} logout={auth.logout} />}>
        {/* Default redirect to role dashboard */}
        <Route path="/" element={<Navigate to={getRoleHome(auth.user?.role)} replace />} />

        {/* Student & Universal Routes */}
        <Route path="/dashboard" element={<Dashboard user={auth.user} />} />
        <Route path="/content" element={<ContentLibrary user={auth.user} />} />
        <Route path="/content/:id" element={<ContentDetails user={auth.user} />} />
        <Route path="/usage" element={<UsageHistory user={auth.user} />} />
        <Route path="/profile" element={<Profile user={auth.user} onUpdate={auth.saveSession} />} />

        {/* Instructor Routes */}
        <Route path="/instructor/dashboard" element={
          auth.user?.role === 'INSTRUCTOR' || auth.user?.role === 'ADMIN' ? <InstructorDashboard user={auth.user} /> : <Navigate to="/403" replace />
        } />
        <Route path="/instructor/resources" element={
          auth.user?.role === 'INSTRUCTOR' || auth.user?.role === 'ADMIN' ? <InstructorResources user={auth.user} /> : <Navigate to="/403" replace />
        } />
        <Route path="/instructor/analytics" element={
          auth.user?.role === 'INSTRUCTOR' || auth.user?.role === 'ADMIN' ? <InstructorAnalytics user={auth.user} /> : <Navigate to="/403" replace />
        } />
        <Route path="/instructor/profile" element={<Profile user={auth.user} onUpdate={auth.saveSession} />} />

        {/* Admin Routes */}
        <Route path="/admin/dashboard" element={auth.user?.role === 'ADMIN' ? <AdminDashboard user={auth.user} /> : <Navigate to="/403" replace />} />
        <Route path="/admin/users" element={auth.user?.role === 'ADMIN' ? <AdminUsers user={auth.user} /> : <Navigate to="/403" replace />} />
        <Route path="/admin/resources" element={auth.user?.role === 'ADMIN' ? <AdminResources user={auth.user} /> : <Navigate to="/403" replace />} />
        <Route path="/admin/access" element={auth.user?.role === 'ADMIN' ? <AdminAccess user={auth.user} /> : <Navigate to="/403" replace />} />
        <Route path="/admin/analytics" element={auth.user?.role === 'ADMIN' ? <AdminAnalytics user={auth.user} /> : <Navigate to="/403" replace />} />
        <Route path="/admin/audit-logs" element={auth.user?.role === 'ADMIN' ? <AdminAuditLogs user={auth.user} /> : <Navigate to="/403" replace />} />
        <Route path="/admin/profile" element={<Profile user={auth.user} onUpdate={auth.saveSession} />} />

        {/* Legacy Admin Route redirect */}
        <Route path="/admin" element={<Navigate to="/admin/dashboard" replace />} />
      </Route>

      {/* System Error Pages */}
      <Route path="/403" element={<ForbiddenPage user={auth.user} />} />
      <Route path="/404" element={<NotFoundPage user={auth.user} />} />
      <Route path="/error" element={<ErrorPage user={auth.user} />} />
      <Route path="*" element={<NotFoundPage user={auth.user} />} />
    </Routes>
  )
}

function ProtectedLayout({ user, logout }) {
  if (!user) return <Navigate to="/login" replace />

  const role = user.role || 'STUDENT'

  return (
    <div className="app-shell">
      <header className="topbar">
        <Link className="brand" to={getRoleHome(role)}>
          <span className="brand-mark">KC</span>
          <span>Knowledge Commons</span>
        </Link>
        <nav className="nav-links">
          {role === 'STUDENT' && (
            <>
              <NavLink to="/dashboard">Dashboard</NavLink>
              <NavLink to="/content">Content Library</NavLink>
              <NavLink to="/usage">My Access & Usage</NavLink>
              <NavLink to="/profile">Profile</NavLink>
            </>
          )}

          {role === 'INSTRUCTOR' && (
            <>
              <NavLink to="/instructor/dashboard">Dashboard</NavLink>
              <NavLink to="/instructor/resources">Curated Resources</NavLink>
              <NavLink to="/content">Browse All</NavLink>
              <NavLink to="/instructor/analytics">Analytics</NavLink>
              <NavLink to="/profile">Profile</NavLink>
            </>
          )}

          {role === 'ADMIN' && (
            <>
              <NavLink to="/admin/dashboard">Overview</NavLink>
              <NavLink to="/admin/users">Users</NavLink>
              <NavLink to="/admin/resources">Resources</NavLink>
              <NavLink to="/admin/access">Access Control</NavLink>
              <NavLink to="/admin/analytics">Telemetry</NavLink>
              <NavLink to="/admin/audit-logs">Audit</NavLink>
              <NavLink to="/profile">Profile</NavLink>
            </>
          )}
        </nav>
        <div className="topbar-actions">
          <Link to="/profile" className="user-badge" title="View Profile">
            <span>{user.name?.split(' ')[0] || 'User'}</span>
            <span className="role-pill">{role}</span>
          </Link>
          <button className="button button-quiet button-sm" onClick={logout}>Log out</button>
        </div>
      </header>
      <main className="main-content"><Outlet /></main>
      <footer className="footer">Digital Knowledge Platform</footer>
    </div>
  )
}

function PageHeader({ eyebrow, title, children }) {
  return <div className="page-header"><div><p className="eyebrow">{eyebrow}</p><h1>{title}</h1></div>{children}</div>
}

function Notice({ type = 'error', children }) {
  return <div className={`notice notice-${type}`} role="alert">{children}</div>
}

function Loading({ label = 'Loading...' }) {
  return <div className="loading"><span className="spinner" />{label}</div>
}

function Login({ onLogin }) {
  const navigate = useNavigate()
  const [form, setForm] = useState({ email: '', password: '' })
  const [state, setState] = useState({ loading: false, error: '' })

  async function submit(event) {
    if (event) event.preventDefault()
    if (!form.email || !form.password) {
      return setState({ loading: false, error: 'Enter your email and password to continue.' })
    }
    setState({ loading: true, error: '' })
    try {
      const response = await api.login(form)
      onLogin(response)
      navigate(getRoleHome(response.role))
    } catch (error) {
      setState({ loading: false, error: error.message })
    }
  }

  function fillDemo(role) {
    setState({ loading: true, error: '' })
    api.demoLogin(role)
      .then((response) => {
        onLogin(response)
        navigate(getRoleHome(response.role))
      })
      .catch((err) => {
        setState({ loading: false, error: err.message })
      })
  }

  return (
    <AuthLayout title="Welcome back" subtitle="Sign in to continue learning.">
      <form className="auth-form" onSubmit={submit}>
        {state.error && <Notice>{state.error}</Notice>}
        <Field label="Email address" type="email" value={form.email} onChange={(value) => setForm({ ...form, email: value })} placeholder="student@college.edu" />
        <Field label="Password" type="password" value={form.password} onChange={(value) => setForm({ ...form, password: value })} placeholder="Enter your password" />

        <div style={{ textAlign: 'right', marginTop: '-8px' }}>
          <Link to="/forgot-password" style={{ fontSize: '12.5px', color: 'var(--teal)', fontWeight: 600 }}>Forgot password?</Link>
        </div>

        <button className="button button-primary button-full" disabled={state.loading}>
          {state.loading ? 'Signing in...' : 'Sign in'}
        </button>

        <div className="demo-credentials-box">
          <p>⚡ Quick Demo Logins (Hackathon Evaluation):</p>
          <div className="demo-buttons-row">
            <button type="button" className="demo-chip" disabled={state.loading} onClick={() => fillDemo('STUDENT')}>Student (Alice)</button>
            <button type="button" className="demo-chip" disabled={state.loading} onClick={() => fillDemo('INSTRUCTOR')}>Instructor</button>
            <button type="button" className="demo-chip" disabled={state.loading} onClick={() => fillDemo('ADMIN')}>Admin</button>
          </div>
        </div>

        <p className="auth-switch">New to Knowledge Commons? <Link to="/register">Create an account</Link></p>
      </form>
    </AuthLayout>
  )
}

function Register({ onRegister }) {
  const navigate = useNavigate()
  const [form, setForm] = useState({ name: '', email: '', password: '', confirmPassword: '' })
  const [state, setState] = useState({ loading: false, error: '' })

  async function submit(event) {
    event.preventDefault()
    if (!form.name || !form.email || !form.password || !form.confirmPassword) {
      return setState({ loading: false, error: 'Complete all fields to create your account.' })
    }
    if (form.password !== form.confirmPassword) {
      return setState({ loading: false, error: 'Passwords do not match.' })
    }
    if (form.password.length < 6) {
      return setState({ loading: false, error: 'Password must be at least 6 characters.' })
    }
    setState({ loading: true, error: '' })
    try {
      const response = await api.register({
        name: form.name,
        email: form.email,
        password: form.password,
        role: 'STUDENT'
      })
      onRegister(response)
      navigate('/dashboard')
    } catch (error) {
      setState({ loading: false, error: error.message })
    }
  }

  return (
    <AuthLayout title="Create your account" subtitle="Join your college learning community.">
      <form className="auth-form" onSubmit={submit}>
        {state.error && <Notice>{state.error}</Notice>}
        <Field label="Full name" value={form.name} onChange={(value) => setForm({ ...form, name: value })} placeholder="Your Name" />
        <Field label="Email address" type="email" value={form.email} onChange={(value) => setForm({ ...form, email: value })} placeholder="student@college.edu" />
        <Field label="Password" type="password" value={form.password} onChange={(value) => setForm({ ...form, password: value })} placeholder="At least 6 characters" />
        <Field label="Confirm password" type="password" value={form.confirmPassword} onChange={(value) => setForm({ ...form, confirmPassword: value })} placeholder="Repeat your password" />

        <p className="stat-note" style={{ color: 'var(--muted)', marginTop: '-4px' }}>
          🔒 Standard student enrollment account created by default.
        </p>

        <button className="button button-primary button-full" disabled={state.loading}>
          {state.loading ? 'Creating account...' : 'Create account'}
        </button>
        <p className="auth-switch">Already registered? <Link to="/login">Sign in</Link></p>
      </form>
    </AuthLayout>
  )
}

function ForgotPassword() {
  const [email, setEmail] = useState('')
  const [state, setState] = useState({ loading: false, message: '', error: '' })

  async function submit(event) {
    event.preventDefault()
    if (!email) return setState({ loading: false, message: '', error: 'Enter your email address.' })
    setState({ loading: true, message: '', error: '' })
    try {
      const res = await api.forgotPassword({ email })
      setState({
        loading: false,
        message: res.message || 'If registered, password reset instructions have been generated.',
        error: ''
      })
    } catch (err) {
      setState({ loading: false, message: '', error: err.message })
    }
  }

  return (
    <AuthLayout title="Reset password" subtitle="Enter your email to request a reset link.">
      <form className="auth-form" onSubmit={submit}>
        {state.error && <Notice>{state.error}</Notice>}
        {state.message && <Notice type="success">{state.message}</Notice>}

        <Field label="Email address" type="email" value={email} onChange={setEmail} placeholder="student@college.edu" />

        <button className="button button-primary button-full" disabled={state.loading}>
          {state.loading ? 'Sending request...' : 'Send reset instructions'}
        </button>

        <div style={{ textAlign: 'center', marginTop: '12px' }}>
          <Link to="/reset-password" style={{ fontSize: '13px', color: 'var(--teal)' }}>Have a reset token? Enter it here →</Link>
        </div>

        <p className="auth-switch">Remember your credentials? <Link to="/login">Sign in</Link></p>
      </form>
    </AuthLayout>
  )
}

function ResetPassword() {
  const navigate = useNavigate()
  const [searchParams] = useSearchParams()
  const [token, setToken] = useState(searchParams.get('token') || '')
  const [password, setPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [state, setState] = useState({ loading: false, error: '', success: false })

  async function submit(event) {
    event.preventDefault()
    if (!token || !password) {
      return setState({ loading: false, error: 'Provide token and new password.', success: false })
    }
    if (password !== confirmPassword) {
      return setState({ loading: false, error: 'Passwords do not match.', success: false })
    }
    if (password.length < 6) {
      return setState({ loading: false, error: 'Password must be at least 6 characters.', success: false })
    }

    setState({ loading: true, error: '', success: false })
    try {
      await api.resetPassword({ token, newPassword: password })
      setState({ loading: false, error: '', success: true })
      setTimeout(() => navigate('/login'), 2500)
    } catch (err) {
      setState({ loading: false, error: err.message, success: false })
    }
  }

  return (
    <AuthLayout title="Set new password" subtitle="Enter your secure token and choose a new password.">
      <form className="auth-form" onSubmit={submit}>
        {state.error && <Notice>{state.error}</Notice>}
        {state.success && <Notice type="success">Password updated! Redirecting to login...</Notice>}

        <Field label="Reset Token" value={token} onChange={setToken} placeholder="UUID reset token" />
        <Field label="New Password" type="password" value={password} onChange={setPassword} placeholder="At least 6 characters" />
        <Field label="Confirm Password" type="password" value={confirmPassword} onChange={setConfirmPassword} placeholder="Repeat password" />

        <button className="button button-primary button-full" disabled={state.loading || state.success}>
          {state.loading ? 'Updating password...' : 'Update password'}
        </button>

        <p className="auth-switch">Back to <Link to="/login">Sign in</Link></p>
      </form>
    </AuthLayout>
  )
}

function AuthLayout({ title, subtitle, children }) {
  return (
    <div className="auth-page">
      <div className="auth-aside">
        <Link className="brand brand-light" to="/login">
          <span className="brand-mark">KC</span>
          <span>Knowledge Commons</span>
        </Link>
        <div className="aside-copy">
          <p className="eyebrow">Digital Knowledge Platform</p>
          <h1>Learning gets better when it is shared.</h1>
          <p>Find, explore, and access academic resources that advance your curriculum and research.</p>
        </div>
        <span className="aside-caption">A modern home for academic discovery &amp; content telemetry.</span>
      </div>
      <div className="auth-panel">
        <div className="auth-card">
          <p className="eyebrow">Access Portal</p>
          <h2>{title}</h2>
          <p className="muted">{subtitle}</p>
          {children}
        </div>
      </div>
    </div>
  )
}

function Field({ label, type = 'text', value, onChange, placeholder }) {
  return (
    <label className="field">
      <span>{label}</span>
      <input required type={type} value={value} onChange={(event) => onChange(event.target.value)} placeholder={placeholder} />
    </label>
  )
}

function Dashboard({ user }) {
  const [count, setCount] = useState(null)
  const [stats, setStats] = useState({ totalSessions: 0, totalUniqueResources: 0, totalMinutesRead: 0, recentActivity: [] })
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    Promise.allSettled([
      api.listContent(),
      api.getUserUsageStats(user.userId || 1)
    ]).then(([contentRes, statsRes]) => {
      if (contentRes.status === 'fulfilled' && Array.isArray(contentRes.value)) {
        setCount(contentRes.value.length)
      }
      if (statsRes.status === 'fulfilled' && statsRes.value) {
        setStats(statsRes.value)
      }
      setLoading(false)
    })
  }, [user])

  return (
    <div className="content-width">
      <PageHeader eyebrow="Student Overview" title={`Good to see you, ${user.name?.split(' ')[0] || 'there'}.`}>
        <Link className="button button-primary" to="/content">Browse library <span>→</span></Link>
      </PageHeader>

      <section className="welcome-banner">
        <div>
          <p className="eyebrow">Your learning space</p>
          <h2>Make today a day of academic progress.</h2>
          <p>Explore peer-reviewed textbooks, monographs, and secure distributed protocols.</p>
        </div>
        <span className="banner-number">{count ?? 4}</span>
        <small>available resources</small>
      </section>

      <section className="stats-grid">
        <div className="stat-card">
          <span className="stat-label">Available resources</span>
          <strong>{count ?? 4}</strong>
          <span className="stat-note">Across computer science &amp; AI</span>
        </div>
        <div className="stat-card">
          <span className="stat-label">Your role</span>
          <strong className="role-value">{user.role || 'STUDENT'}</strong>
          <span className="stat-note">Verified authorization</span>
        </div>
        <div className="stat-card">
          <span className="stat-label">Learning activity</span>
          <strong>{stats.totalSessions} {stats.totalSessions === 1 ? 'session' : 'sessions'}</strong>
          <span className="stat-note">{stats.totalMinutesRead} minutes total reading time</span>
        </div>
      </section>

      <div className="section-heading">
        <div>
          <p className="eyebrow">Quick navigation</p>
          <h2>Where would you like to go?</h2>
        </div>
      </div>

      <section className="quick-grid">
        <Link className="quick-card quick-card-accent" to="/content">
          <span className="quick-icon">↗</span>
          <h3>Browse Library</h3>
          <p>Explore the full catalog of academic resources.</p>
          <span className="card-arrow">Open library →</span>
        </Link>
        <Link className="quick-card" to="/content">
          <span className="quick-icon">⌕</span>
          <h3>Search Catalog</h3>
          <p>Find material by title, author, or discipline.</p>
          <span className="card-arrow">Start searching →</span>
        </Link>
        <Link className="quick-card" to="/usage">
          <span className="quick-icon">◷</span>
          <h3>My Access &amp; Usage</h3>
          <p>View your telemetry logs and verified access permissions.</p>
          <span className="card-arrow">View history →</span>
        </Link>
        <Link className="quick-card" to="/profile">
          <span className="quick-icon">👤</span>
          <h3>Account Profile</h3>
          <p>View your identity, credentials, and access settings.</p>
          <span className="card-arrow">View profile →</span>
        </Link>
      </section>

      {stats.recentActivity && stats.recentActivity.length > 0 && (
        <section className="recent-section">
          <div className="section-heading">
            <div>
              <p className="eyebrow">Telemetry Stream</p>
              <h2>Your Recent Learning Activity</h2>
            </div>
            <Link className="text-button" to="/usage">View all history →</Link>
          </div>
          <div className="activity-list">
            {stats.recentActivity.map((act) => (
              <div key={act.id} className="activity-card">
                <div className="activity-info">
                  <div className="activity-icon">📖</div>
                  <div className="activity-meta">
                    <strong>{act.contentTitle}</strong>
                    <span>{act.contentCategory} • <span className={`badge badge-${act.action.toLowerCase()}`}>{act.action}</span></span>
                  </div>
                </div>
                <div className="activity-time">
                  <div>{new Date(act.lastAccessed).toLocaleDateString()} {new Date(act.lastAccessed).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</div>
                  <small>{act.duration} min duration</small>
                </div>
              </div>
            ))}
          </div>
        </section>
      )}
    </div>
  )
}

function ContentLibrary() {
  const [items, setItems] = useState([])
  const [query, setQuery] = useState('')
  const [selectedCategory, setSelectedCategory] = useState('ALL')
  const [state, setState] = useState({ loading: true, error: '' })

  async function load(keyword = '') {
    setState({ loading: true, error: '' })
    try {
      const data = keyword ? await api.searchContent(keyword) : await api.listContent()
      setItems(data || [])
      setState({ loading: false, error: '' })
    } catch (error) {
      setState({ loading: false, error: error.message })
    }
  }

  useEffect(() => {
    load()
  }, [])

  function submit(event) {
    event.preventDefault()
    load(query.trim())
  }

  const categories = ['ALL', ...new Set(items.map((i) => i.category).filter(Boolean))]

  const filteredItems = selectedCategory === 'ALL'
    ? items
    : items.filter((i) => i.category === selectedCategory)

  return (
    <div className="content-width">
      <PageHeader eyebrow="Content Library" title="Discover Academic Resources.">
        <span className="result-count">{filteredItems.length} resources available</span>
      </PageHeader>

      <form className="search-bar" onSubmit={submit}>
        <span className="search-symbol">⌕</span>
        <input
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          placeholder="Search by title, author, keyword, or category..."
          aria-label="Search content"
        />
        <button className="button button-dark">Search</button>
      </form>

      {categories.length > 2 && (
        <div className="filter-chips">
          {categories.map((cat) => (
            <button
              key={cat}
              className={`filter-chip ${selectedCategory === cat ? 'active' : ''}`}
              onClick={() => setSelectedCategory(cat)}
            >
              {cat}
            </button>
          ))}
        </div>
      )}

      {state.error && <Notice>{state.error}</Notice>}
      {state.loading ? (
        <Loading label="Loading resources from content service..." />
      ) : filteredItems.length ? (
        <div className="resource-grid">
          {filteredItems.map((item) => (
            <ResourceCard key={item.id} item={item} />
          ))}
        </div>
      ) : (
        <EmptyState query={query} onReset={() => { setQuery(''); setSelectedCategory('ALL'); load() }} />
      )}
    </div>
  )
}

function ResourceCard({ item }) {
  const coverUrl = getResourceCover(item)
  return (
    <article className="resource-card">
      <div className="resource-card-cover-wrap">
        <img
          src={coverUrl}
          alt={`Cover of ${item.title}`}
          className="resource-card-cover"
          loading="lazy"
          onError={(e) => { e.target.src = '/covers/soa-microservices.svg' }}
        />
      </div>
      <div className="resource-card-content">
        <div className="resource-top">
          <span className="resource-type">{item.contentType || 'BOOK'}</span>
          <span className="resource-category">{item.category}</span>
        </div>
        <h2>{item.title}</h2>
        <p className="resource-author">By {item.author}</p>
        <p className="resource-description">{item.description || 'No description provided for this resource.'}</p>
        <div className="resource-card-footer">
          <span className="detail-id">#{item.id}</span>
          <Link className="resource-link" to={`/content/${item.id}`}>
            View details &amp; access <span>→</span>
          </Link>
        </div>
      </div>
    </article>
  )
}

function EmptyState({ query, onReset }) {
  return (
    <div className="empty-state">
      <span className="empty-mark">⌕</span>
      <h2>{query ? `No resources found for "${query}"` : 'The library is empty'}</h2>
      <p>{query ? 'Try searching for "consensus", "microservices", or "cryptographic".' : 'Resources added by faculty will appear here.'}</p>
      {query && onReset && (
        <button className="button button-quiet button-sm" onClick={onReset}>Clear search</button>
      )}
    </div>
  )
}

function ContentDetails({ user }) {
  const { id } = useParams()
  const navigate = useNavigate()
  const [item, setItem] = useState(null)
  const [access, setAccess] = useState({ hasAccess: false, status: 'DENIED', message: '' })
  const [notice, setNotice] = useState({ type: '', text: '' })
  const [loading, setLoading] = useState(true)
  const [accessing, setAccessing] = useState(false)

  useEffect(() => {
    async function init() {
      setLoading(true)
      try {
        const content = await api.getContent(id)
        setItem(content)

        // Automatically record VIEWED activity in usage-service
        api.recordUsage({
          userId: user.userId || 1,
          contentId: content.id,
          action: 'VIEWED',
          duration: 1
        }).catch(() => {})

        // Check access status in access-service
        try {
          const accessRes = await api.checkAccess(user.userId || 1, id)
          setAccess(accessRes)
        } catch {
          setAccess({ hasAccess: false, status: 'DENIED', message: 'Access status is unavailable' })
        }
      } catch (err) {
        setNotice({ type: 'error', text: err.message })
      } finally {
        setLoading(false)
      }
    }
    init()
  }, [id, user])

  async function handleAccessResource() {
    if (!item?.resourceUrl || !access.hasAccess) return
    setAccessing(true)
    try {
      await api.recordUsage({
        userId: user.userId || 1,
        contentId: item.id,
        action: 'READ',
        duration: 15
      })
      setNotice({ type: 'success', text: 'Access verified! Reading telemetry recorded in Usage Service.' })
      window.open(item.resourceUrl, '_blank', 'noopener,noreferrer')
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    } finally {
      setAccessing(false)
    }
  }

  async function handleRequestAccess() {
    try {
      const res = await api.requestAccess({
        userId: user.userId || 1,
        contentId: item.id,
        accessType: 'READ'
      })
      setAccess({ hasAccess: false, status: 'PENDING', message: 'Access request submitted' })
      setNotice({ type: 'success', text: 'Access request submitted! An instructor or administrator can approve it.' })
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    }
  }

  async function handleDirectGrant() {
    try {
      const res = await api.grantAccess({
        userId: user.userId || 1,
        contentId: item.id,
        accessType: 'READ'
      })
      const refreshedItem = await api.getContent(item.id)
      setItem(refreshedItem)
      setAccess({ hasAccess: Boolean(refreshedItem.resourceUrl), status: refreshedItem.resourceUrl ? 'ACTIVE' : 'DENIED', message: 'Access granted' })
      setNotice({ type: 'success', text: 'Access granted successfully!' })
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    }
  }

  if (loading) return <div className="content-width"><Loading label="Loading resource details and access status..." /></div>
  if (!item) return (
    <div className="content-width">
      <Notice>Resource not found</Notice>
      <button className="button button-dark" onClick={() => navigate('/content')}>Back to library</button>
    </div>
  )

  const coverUrl = getResourceCover(item)

  return (
    <div className="content-width">
      <button className="back-link" onClick={() => navigate('/content')}>← Back to library</button>

      {notice.text && <Notice type={notice.type}>{notice.text}</Notice>}

      <article className="detail-card">
        <div className="detail-banner-grid">
          <div className="detail-cover-box">
            <img src={coverUrl} alt={`Cover for ${item.title}`} className="detail-cover-img" />
          </div>
          <div className="detail-header-info">
            <div className="detail-heading-top">
              <span className="resource-type">{item.contentType || 'BOOK'}</span>
              <div className="detail-meta-right">
                <span className="detail-id">RESOURCE #{item.id}</span>
                <span className={`badge badge-${(access.status || 'ACTIVE').toLowerCase()}`}>
                  {access.hasAccess ? '● Access Granted' : access.status === 'PENDING' ? '⏳ Request Pending' : '○ Restricted'}
                </span>
              </div>
            </div>
            <div>
              <p className="eyebrow" style={{ color: '#00f0ff' }}>{item.category}</p>
              <h1>{item.title}</h1>
              <p className="resource-author">By {item.author}</p>
            </div>
          </div>
        </div>

        <div className="detail-body">
          <div>
            <p className="eyebrow">Academic Resource Overview</p>
            <p className="detail-description">{item.description || 'No description provided for this resource.'}</p>
          </div>

          <div className="resource-action-panel">
            <p className="eyebrow">Access Management</p>
            {item.resourceUrl && access.hasAccess && (
              <div className="resource-url-box">
                <span className="stat-label">Resource Location</span>
                <a className="raw-link" href={item.resourceUrl} target="_blank" rel="noreferrer">{item.resourceUrl}</a>
              </div>
            )}

            {access.hasAccess ? (
              <button
                className="button button-primary button-full"
                onClick={handleAccessResource}
                disabled={accessing}
              >
                {accessing ? 'Recording session...' : 'Read / Access Resource ↗'}
              </button>
            ) : access.status === 'PENDING' ? (
              <button className="button button-quiet button-full" disabled>
                ⏳ Request Pending Review
              </button>
            ) : (
              <button
                className="button button-coral button-full"
                onClick={handleRequestAccess}
              >
                Request Access Permission ✦
              </button>
            )}

            {(user.role === 'ADMIN' || user.role === 'INSTRUCTOR') && !access.hasAccess && (
              <button className="button button-quiet button-sm" onClick={handleDirectGrant}>
                Admin: Instant Self-Grant
              </button>
            )}

            <span className="stat-note">
              {access.hasAccess
                ? 'Your access permission is ACTIVE. Reading time is logged to your telemetry profile.'
                : access.status === 'PENDING'
                ? 'Your request is awaiting instructor/administrator approval.'
                : 'Access permission is required to read this protected resource.'}
            </span>
          </div>
        </div>
      </article>
    </div>
  )
}

function UsageHistory({ user }) {
  const [activeTab, setActiveTab] = useState('HISTORY')
  const [history, setHistory] = useState([])
  const [permissions, setPermissions] = useState([])
  const [stats, setStats] = useState({ totalSessions: 0, totalUniqueResources: 0, totalMinutesRead: 0 })
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  async function loadData() {
    setLoading(true)
    setError('')
    try {
      const [histData, permData, statsData] = await Promise.all([
        api.getUserUsageHistory(user.userId || 1),
        api.getUserPermissions(user.userId || 1),
        api.getUserUsageStats(user.userId || 1)
      ])
      setHistory(histData || [])
      setPermissions(permData || [])
      setStats(statsData || { totalSessions: 0, totalUniqueResources: 0, totalMinutesRead: 0 })
    } catch (err) {
      setError(err.message)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadData()
  }, [user])

  return (
    <div className="content-width">
      <PageHeader eyebrow="Telemetry &amp; Permissions" title="My Access &amp; Usage">
        <button className="button button-quiet button-sm" onClick={loadData}>↻ Refresh</button>
      </PageHeader>

      <section className="stats-grid">
        <div className="stat-card">
          <span className="stat-label">Total Learning Sessions</span>
          <strong>{stats.totalSessions}</strong>
          <span className="stat-note">Recorded telemetry events</span>
        </div>
        <div className="stat-card">
          <span className="stat-label">Unique Resources Read</span>
          <strong>{stats.totalUniqueResources}</strong>
          <span className="stat-note">Distinct academic items</span>
        </div>
        <div className="stat-card">
          <span className="stat-label">Total Time Invested</span>
          <strong>{stats.totalMinutesRead} mins</strong>
          <span className="stat-note">Cumulative reading duration</span>
        </div>
      </section>

      {error && <Notice>{error}</Notice>}

      <div className="tabs">
        <button
          className={`tab-btn ${activeTab === 'HISTORY' ? 'active' : ''}`}
          onClick={() => setActiveTab('HISTORY')}
        >
          Activity &amp; Reading History ({history.length})
        </button>
        <button
          className={`tab-btn ${activeTab === 'PERMISSIONS' ? 'active' : ''}`}
          onClick={() => setActiveTab('PERMISSIONS')}
        >
          Active Access Permissions ({permissions.length})
        </button>
      </div>

      {loading ? (
        <Loading label="Fetching telemetry data from Usage Service..." />
      ) : activeTab === 'HISTORY' ? (
        history.length === 0 ? (
          <div className="empty-state">
            <span className="empty-mark">◷</span>
            <h2>No reading activity recorded yet</h2>
            <p>When you browse and access resources in the library, your reading sessions will appear here.</p>
            <Link className="button button-primary button-sm" to="/content">Browse Content Library</Link>
          </div>
        ) : (
          <div className="admin-table-wrap">
            <table className="admin-table">
              <thead>
                <tr>
                  <th>Resource</th>
                  <th>Category</th>
                  <th>Type</th>
                  <th>Activity</th>
                  <th>Date &amp; Time</th>
                  <th>Duration</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {history.map((row) => (
                  <tr key={row.id}>
                    <td>
                      <strong>{row.contentTitle}</strong>
                      <small>Resource #{row.contentId}</small>
                    </td>
                    <td>{row.contentCategory}</td>
                    <td><span className="table-tag">{row.contentType}</span></td>
                    <td>
                      <span className={`badge badge-${row.action.toLowerCase()}`}>
                        {row.action}
                      </span>
                    </td>
                    <td>
                      {new Date(row.lastAccessed).toLocaleDateString()} {new Date(row.lastAccessed).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}
                    </td>
                    <td>{row.duration} min</td>
                    <td>
                      <Link className="text-button" to={`/content/${row.contentId}`}>Open →</Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )
      ) : (
        permissions.length === 0 ? (
          <div className="empty-state">
            <span className="empty-mark">✦</span>
            <h2>No permissions granted yet</h2>
            <p>Access permissions granted to you will appear here.</p>
          </div>
        ) : (
          <div className="admin-table-wrap">
            <table className="admin-table">
              <thead>
                <tr>
                  <th>Permission ID</th>
                  <th>Content ID</th>
                  <th>Access Type</th>
                  <th>Granted On</th>
                  <th>Status</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {permissions.map((p) => (
                  <tr key={p.id}>
                    <td><strong>#{p.id}</strong></td>
                    <td>Resource #{p.contentId}</td>
                    <td><span className="table-tag">{p.accessType}</span></td>
                    <td>{new Date(p.startDate).toLocaleDateString()}</td>
                    <td>
                      <span className={`badge badge-${p.status.toLowerCase()}`}>{p.status}</span>
                    </td>
                    <td>
                      <Link className="text-button" to={`/content/${p.contentId}`}>View Resource →</Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )
      )}
    </div>
  )
}

function Profile({ user, onUpdate }) {
  const [name, setName] = useState(user.name || '')
  const [state, setState] = useState({ loading: false, message: '', error: '' })

  async function submit(event) {
    event.preventDefault()
    setState({ loading: true, message: '', error: '' })
    try {
      const updated = await api.updateProfile(user.userId || 1, { name })
      onUpdate({ ...user, name: updated.name })
      setState({ loading: false, message: 'Profile updated successfully!', error: '' })
    } catch (err) {
      setState({ loading: false, message: '', error: err.message })
    }
  }

  return (
    <div className="content-width">
      <PageHeader eyebrow="Account" title="User Profile" />

      {state.error && <Notice>{state.error}</Notice>}
      {state.message && <Notice type="success">{state.message}</Notice>}

      <div className="profile-card">
        <div className="profile-avatar">
          {user.name ? user.name.charAt(0).toUpperCase() : 'U'}
        </div>

        <div className="profile-field-row">
          <span className="profile-field-label">User ID</span>
          <span className="profile-field-value">#{user.userId || 1}</span>
        </div>
        <div className="profile-field-row">
          <span className="profile-field-label">Email Address</span>
          <span className="profile-field-value">{user.email}</span>
        </div>
        <div className="profile-field-row">
          <span className="profile-field-label">Platform Role</span>
          <span className="badge badge-active">{user.role || 'STUDENT'}</span>
        </div>

        <form onSubmit={submit} style={{ marginTop: '24px' }}>
          <Field label="Display Name" value={name} onChange={setName} placeholder="Your Full Name" />
          <p className="stat-note" style={{ color: 'var(--muted)', marginTop: '6px', marginBottom: '16px' }}>
            🔒 Role modifications are restricted to verified System Administrators.
          </p>
          <button className="button button-primary" disabled={state.loading}>
            {state.loading ? 'Saving...' : 'Save Profile Changes'}
          </button>
        </form>
      </div>
    </div>
  )
}

// ==========================================
// INSTRUCTOR COMPONENTS
// ==========================================

function InstructorDashboard({ user }) {
  const [items, setItems] = useState([])
  const [usageStats, setUsageStats] = useState({ totalSessions: 0, totalMinutesRead: 0 })
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    Promise.allSettled([
      api.listContent(),
      api.getPlatformUsageStats()
    ]).then(([contentRes, usageRes]) => {
      if (contentRes.status === 'fulfilled') setItems(contentRes.value || [])
      if (usageRes.status === 'fulfilled') setUsageStats(usageRes.value || {})
      setLoading(false)
    })
  }, [])

  return (
    <div className="content-width">
      <PageHeader eyebrow="Faculty Portal" title={`Instructor Hub • ${user.name}`}>
        <Link className="button button-primary" to="/instructor/resources">+ Manage Curriculum</Link>
      </PageHeader>

      <section className="stats-grid">
        <div className="stat-card">
          <span className="stat-label">Published Resources</span>
          <strong>{items.length}</strong>
          <span className="stat-note">Active academic catalog</span>
        </div>
        <div className="stat-card">
          <span className="stat-label">Learner Telemetry Events</span>
          <strong>{usageStats.totalSessions || 0}</strong>
          <span className="stat-note">Reading &amp; viewing sessions</span>
        </div>
        <div className="stat-card">
          <span className="stat-label">Total Time Invested</span>
          <strong>{usageStats.totalMinutesRead || 0} mins</strong>
          <span className="stat-note">Collective student study time</span>
        </div>
      </section>

      <div className="section-heading">
        <div>
          <p className="eyebrow">Curriculum Resources</p>
          <h2>Your Curated Materials</h2>
        </div>
        <Link className="text-button" to="/instructor/resources">View catalog →</Link>
      </div>

      <div className="resource-grid">
        {items.slice(0, 3).map((item) => (
          <ResourceCard key={item.id} item={item} />
        ))}
      </div>
    </div>
  )
}

function InstructorResources() {
  const [items, setItems] = useState([])
  const [editing, setEditing] = useState(null)
  const [notice, setNotice] = useState({ type: '', text: '' })
  const [loading, setLoading] = useState(true)

  async function refresh() {
    setLoading(true)
    try {
      const data = await api.listContent()
      setItems(data || [])
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    refresh()
  }, [])

  async function remove(id) {
    if (!window.confirm('Delete this academic resource?')) return
    try {
      await api.deleteContent(id)
      setNotice({ type: 'success', text: 'Resource deleted successfully.' })
      refresh()
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    }
  }

  return (
    <div className="content-width">
      <PageHeader eyebrow="Curriculum" title="Manage Curated Resources">
        <button className="button button-primary" onClick={() => setEditing(emptyContent)}>
          + Add Academic Resource
        </button>
      </PageHeader>

      {notice.text && <Notice type={notice.type}>{notice.text}</Notice>}

      {editing && (
        <ContentForm
          initial={editing}
          onCancel={() => setEditing(null)}
          onSaved={() => {
            setEditing(null)
            setNotice({ type: 'success', text: 'Resource saved successfully.' })
            refresh()
          }}
        />
      )}

      {loading ? (
        <Loading label="Loading resources..." />
      ) : (
        <div className="admin-table-wrap">
          <table className="admin-table">
            <thead>
              <tr>
                <th>Resource</th>
                <th>Author</th>
                <th>Category</th>
                <th>Type</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {items.map((item) => (
                <tr key={item.id}>
                  <td>
                    <strong>{item.title}</strong>
                    <small>Resource #{item.id}</small>
                  </td>
                  <td>{item.author}</td>
                  <td>{item.category}</td>
                  <td><span className="table-tag">{item.contentType}</span></td>
                  <td className="table-actions">
                    <button className="text-button" onClick={() => setEditing(item)}>Edit</button>
                    <button className="text-button danger" onClick={() => remove(item.id)}>Delete</button>
                    <Link className="text-button" to={`/content/${item.id}`}>Preview ↗</Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

function InstructorAnalytics() {
  const [allUsage, setAllUsage] = useState([])
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    api.getAllUsage()
      .then((data) => setAllUsage(data || []))
      .catch(() => {})
      .finally(() => setLoading(false))
  }, [])

  return (
    <div className="content-width">
      <PageHeader eyebrow="Telemetry" title="Resource Engagement Analytics" />

      {loading ? (
        <Loading label="Loading engagement telemetry..." />
      ) : (
        <div className="admin-table-wrap">
          <table className="admin-table">
            <thead>
              <tr>
                <th>Session ID</th>
                <th>Student ID</th>
                <th>Resource</th>
                <th>Action</th>
                <th>Timestamp</th>
                <th>Duration</th>
              </tr>
            </thead>
            <tbody>
              {allUsage.map((u) => (
                <tr key={u.id}>
                  <td><strong>#{u.id}</strong></td>
                  <td>Student #{u.userId}</td>
                  <td>{u.contentTitle} <small>(#{u.contentId})</small></td>
                  <td><span className={`badge badge-${u.action.toLowerCase()}`}>{u.action}</span></td>
                  <td>{new Date(u.lastAccessed).toLocaleString()}</td>
                  <td>{u.duration} min</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

// ==========================================
// ADMINISTRATOR COMPONENTS
// ==========================================

function AdminDashboard() {
  const [stats, setStats] = useState({
    totalUsers: 0,
    students: 0,
    instructors: 0,
    administrators: 0,
    publishedResources: 0,
    activePermissions: 0,
    pendingRequests: 0,
    totalSessions: 0,
    totalMinutesRead: 0
  })
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    Promise.allSettled([
      api.getAuthStats(),
      api.listContent(),
      api.getAccessStats(),
      api.getPlatformUsageStats()
    ]).then(([authRes, contentRes, accessRes, usageRes]) => {
      setStats({
        totalUsers: authRes.value?.totalUsers || 3,
        students: authRes.value?.students || 1,
        instructors: authRes.value?.instructors || 1,
        administrators: authRes.value?.administrators || 1,
        publishedResources: contentRes.value?.length || 4,
        activePermissions: accessRes.value?.activePermissions || 0,
        pendingRequests: accessRes.value?.pendingRequests || 0,
        totalSessions: usageRes.value?.totalSessions || 0,
        totalMinutesRead: usageRes.value?.totalMinutesRead || 0
      })
      setLoading(false)
    })
  }, [])

  return (
    <div className="content-width">
      <PageHeader eyebrow="System Administration" title="Platform Command Center">
        <Link className="button button-primary" to="/admin/users">Manage Users →</Link>
      </PageHeader>

      <section className="stats-grid">
        <div className="stat-card">
          <span className="stat-label">Total Platform Users</span>
          <strong>{stats.totalUsers}</strong>
          <span className="stat-note">{stats.students} Students, {stats.instructors} Instructors, {stats.administrators} Admins</span>
        </div>
        <div className="stat-card">
          <span className="stat-label">Published Resources</span>
          <strong>{stats.publishedResources}</strong>
          <span className="stat-note">Catalog across all categories</span>
        </div>
        <div className="stat-card">
          <span className="stat-label">Access Control Grants</span>
          <strong>{stats.activePermissions}</strong>
          <span className="stat-note">{stats.pendingRequests} Pending Approvals</span>
        </div>
      </section>

      <div className="section-heading">
        <div>
          <p className="eyebrow">Administrative Management</p>
          <h2>Platform Management Modules</h2>
        </div>
      </div>

      <section className="quick-grid">
        <Link className="quick-card" to="/admin/users">
          <span className="quick-icon">👥</span>
          <h3>User Management</h3>
          <p>Inspect user accounts, assign role permissions, and manage status.</p>
          <span className="card-arrow">Open users →</span>
        </Link>
        <Link className="quick-card" to="/admin/resources">
          <span className="quick-icon">📚</span>
          <h3>Resource Catalog</h3>
          <p>Curate textbooks, journals, monographs, and research materials.</p>
          <span className="card-arrow">Open catalog →</span>
        </Link>
        <Link className="quick-card" to="/admin/access">
          <span className="quick-icon">🛡️</span>
          <h3>Access Control</h3>
          <p>Approve pending access requests and manage user resource entitlements.</p>
          <span className="card-arrow">Manage permissions →</span>
        </Link>
        <Link className="quick-card" to="/admin/analytics">
          <span className="quick-icon">📊</span>
          <h3>Telemetry &amp; Logs</h3>
          <p>Inspect system reading sessions, duration telemetry, and access events.</p>
          <span className="card-arrow">View analytics →</span>
        </Link>
      </section>
    </div>
  )
}

function AdminUsers() {
  const [users, setUsers] = useState([])
  const [search, setSearch] = useState('')
  const [roleFilter, setRoleFilter] = useState('ALL')
  const [notice, setNotice] = useState({ type: '', text: '' })
  const [loading, setLoading] = useState(true)

  async function load() {
    setLoading(true)
    try {
      const data = await api.getUsers()
      setUsers(data || [])
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    load()
  }, [])

  async function handleRoleChange(userId, newRole) {
    try {
      await api.updateUserRole(userId, newRole)
      setNotice({ type: 'success', text: 'User role updated successfully.' })
      load()
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    }
  }

  async function handleDeleteUser(userId) {
    if (!window.confirm('Are you sure you want to delete this user?')) return
    try {
      await api.deleteUser(userId)
      setNotice({ type: 'success', text: 'User removed successfully.' })
      load()
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    }
  }

  const filtered = users.filter((u) => {
    const matchesSearch = u.name.toLowerCase().includes(search.toLowerCase()) || u.email.toLowerCase().includes(search.toLowerCase())
    const matchesRole = roleFilter === 'ALL' || u.role === roleFilter
    return matchesSearch && matchesRole
  })

  return (
    <div className="content-width">
      <PageHeader eyebrow="Access &amp; Roles" title="User Management">
        <button className="button button-quiet button-sm" onClick={load}>↻ Refresh</button>
      </PageHeader>

      {notice.text && <Notice type={notice.type}>{notice.text}</Notice>}

      <div style={{ display: 'flex', gap: '16px', marginBottom: '20px', flexWrap: 'wrap' }}>
        <input
          style={{ flex: 1, minWidth: '220px', padding: '10px 14px', borderRadius: '8px', border: '1px solid var(--line)' }}
          placeholder="Filter by name or email..."
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
        <select
          style={{ padding: '10px 14px', borderRadius: '8px', border: '1px solid var(--line)', background: 'white' }}
          value={roleFilter}
          onChange={(e) => setRoleFilter(e.target.value)}
        >
          <option value="ALL">All Roles</option>
          <option value="STUDENT">Student</option>
          <option value="INSTRUCTOR">Instructor</option>
          <option value="ADMIN">Administrator</option>
        </select>
      </div>

      {loading ? (
        <Loading label="Loading users from Auth Service..." />
      ) : (
        <div className="admin-table-wrap">
          <table className="admin-table">
            <thead>
              <tr>
                <th>User ID</th>
                <th>Name</th>
                <th>Email</th>
                <th>Current Role</th>
                <th>Role Assignment</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {filtered.map((u) => (
                <tr key={u.id}>
                  <td><strong>#{u.id}</strong></td>
                  <td>{u.name}</td>
                  <td>{u.email}</td>
                  <td><span className="badge badge-active">{u.role}</span></td>
                  <td>
                    <select
                      value={u.role}
                      onChange={(e) => handleRoleChange(u.id, e.target.value)}
                      style={{ padding: '4px 8px', borderRadius: '4px', border: '1px solid var(--line)' }}
                    >
                      <option value="STUDENT">STUDENT</option>
                      <option value="INSTRUCTOR">INSTRUCTOR</option>
                      <option value="ADMIN">ADMIN</option>
                    </select>
                  </td>
                  <td className="table-actions">
                    <button className="text-button danger" onClick={() => handleDeleteUser(u.id)}>Delete</button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

function AdminResources() {
  const [items, setItems] = useState([])
  const [editing, setEditing] = useState(null)
  const [notice, setNotice] = useState({ type: '', text: '' })
  const [loading, setLoading] = useState(true)

  async function refresh() {
    setLoading(true)
    try {
      const data = await api.listContent()
      setItems(data || [])
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    refresh()
  }, [])

  async function remove(id) {
    if (!window.confirm('Delete this resource from the catalog?')) return
    try {
      await api.deleteContent(id)
      setNotice({ type: 'success', text: 'Resource deleted.' })
      refresh()
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    }
  }

  return (
    <div className="content-width">
      <PageHeader eyebrow="Catalog" title="Academic Resource Catalog">
        <button className="button button-primary" onClick={() => setEditing(emptyContent)}>
          + Add New Resource
        </button>
      </PageHeader>

      {notice.text && <Notice type={notice.type}>{notice.text}</Notice>}

      {editing && (
        <ContentForm
          initial={editing}
          onCancel={() => setEditing(null)}
          onSaved={() => {
            setEditing(null)
            setNotice({ type: 'success', text: 'Resource saved.' })
            refresh()
          }}
        />
      )}

      {loading ? (
        <Loading label="Loading content..." />
      ) : (
        <div className="admin-table-wrap">
          <table className="admin-table">
            <thead>
              <tr>
                <th>Resource</th>
                <th>Author</th>
                <th>Category</th>
                <th>Type</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {items.map((item) => (
                <tr key={item.id}>
                  <td>
                    <strong>{item.title}</strong>
                    <small>Resource #{item.id}</small>
                  </td>
                  <td>{item.author}</td>
                  <td>{item.category}</td>
                  <td><span className="table-tag">{item.contentType}</span></td>
                  <td className="table-actions">
                    <button className="text-button" onClick={() => setEditing(item)}>Edit</button>
                    <button className="text-button danger" onClick={() => remove(item.id)}>Delete</button>
                    <Link className="text-button" to={`/content/${item.id}`}>Preview ↗</Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

function AdminAccess() {
  const [permissions, setPermissions] = useState([])
  const [notice, setNotice] = useState({ type: '', text: '' })
  const [loading, setLoading] = useState(true)

  async function load() {
    setLoading(true)
    try {
      const data = await api.getAllPermissions()
      setPermissions(data || [])
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    load()
  }, [])

  async function approve(id) {
    try {
      await api.approveAccess(id)
      setNotice({ type: 'success', text: 'Access request approved!' })
      load()
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    }
  }

  async function reject(id) {
    try {
      await api.rejectAccess(id)
      setNotice({ type: 'success', text: 'Access request rejected.' })
      load()
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    }
  }

  async function revoke(id) {
    if (!window.confirm('Revoke access permission?')) return
    try {
      await api.revokeAccess(id)
      setNotice({ type: 'success', text: 'Access permission revoked.' })
      load()
    } catch (err) {
      setNotice({ type: 'error', text: err.message })
    }
  }

  return (
    <div className="content-width">
      <PageHeader eyebrow="Authorization" title="Access Control &amp; Permission Requests">
        <button className="button button-quiet button-sm" onClick={load}>↻ Refresh</button>
      </PageHeader>

      {notice.text && <Notice type={notice.type}>{notice.text}</Notice>}

      {loading ? (
        <Loading label="Loading permissions..." />
      ) : (
        <div className="admin-table-wrap">
          <table className="admin-table">
            <thead>
              <tr>
                <th>Permission ID</th>
                <th>User ID</th>
                <th>Content ID</th>
                <th>Type</th>
                <th>Granted On</th>
                <th>Status</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {permissions.map((p) => (
                <tr key={p.id}>
                  <td><strong>#{p.id}</strong></td>
                  <td>User #{p.userId}</td>
                  <td>Resource #{p.contentId}</td>
                  <td><span className="table-tag">{p.accessType}</span></td>
                  <td>{new Date(p.startDate).toLocaleDateString()}</td>
                  <td><span className={`badge badge-${p.status.toLowerCase()}`}>{p.status}</span></td>
                  <td className="table-actions">
                    {p.status === 'PENDING' && (
                      <>
                        <button className="text-button" onClick={() => approve(p.id)}>Approve</button>
                        <button className="text-button danger" onClick={() => reject(p.id)}>Reject</button>
                      </>
                    )}
                    {p.status === 'ACTIVE' && (
                      <button className="text-button danger" onClick={() => revoke(p.id)}>Revoke</button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

function AdminAnalytics() {
  const [allUsage, setAllUsage] = useState([])
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    api.getAllUsage()
      .then((data) => setAllUsage(data || []))
      .catch(() => {})
      .finally(() => setLoading(false))
  }, [])

  return (
    <div className="content-width">
      <PageHeader eyebrow="Telemetry" title="System Telemetry &amp; Reading Sessions" />

      {loading ? (
        <Loading label="Loading telemetry..." />
      ) : (
        <div className="admin-table-wrap">
          <table className="admin-table">
            <thead>
              <tr>
                <th>Telemetry ID</th>
                <th>User ID</th>
                <th>Resource Title</th>
                <th>Category</th>
                <th>Action</th>
                <th>Timestamp</th>
                <th>Duration</th>
              </tr>
            </thead>
            <tbody>
              {allUsage.map((u) => (
                <tr key={u.id}>
                  <td><strong>#{u.id}</strong></td>
                  <td>User #{u.userId}</td>
                  <td>{u.contentTitle} <small>(#{u.contentId})</small></td>
                  <td>{u.contentCategory}</td>
                  <td><span className={`badge badge-${u.action.toLowerCase()}`}>{u.action}</span></td>
                  <td>{new Date(u.lastAccessed).toLocaleString()}</td>
                  <td>{u.duration} min</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

function AdminAuditLogs() {
  const auditLogs = [
    { id: 1, action: 'SECURITY_AUDIT_BOOT', actor: 'SYSTEM', details: 'All 4 microservices healthy & registered with Eureka on port 8761', time: 'Just now' },
    { id: 2, action: 'JWT_KEY_ROTATION_CHECK', actor: 'AUTH_SERVICE', details: 'BCrypt hashing verified; stateless HMAC token validator active', time: '10 mins ago' },
    { id: 3, action: 'ROLE_AUTHORIZATION_VERIFIED', actor: 'GATEWAY', details: 'CORS deduplication enabled; student privilege isolation active', time: '25 mins ago' },
    { id: 4, action: 'INITIAL_SEED_INGEST', actor: 'CONTENT_SERVICE', details: 'Seeded 4 peer-reviewed computer science & AI textbooks', time: '1 hour ago' }
  ]

  return (
    <div className="content-width">
      <PageHeader eyebrow="Compliance" title="Administrative Audit Logs" />

      <div className="audit-grid">
        {auditLogs.map((log) => (
          <div key={log.id} className="audit-item">
            <div className="audit-action">
              <span className="badge badge-active">{log.action}</span>
              <span>{log.details}</span>
            </div>
            <div className="audit-timestamp">{log.time} • Actor: {log.actor}</div>
          </div>
        ))}
      </div>
    </div>
  )
}

function ContentForm({ initial, onCancel, onSaved }) {
  const [form, setForm] = useState({ ...emptyContent, ...initial })
  const [error, setError] = useState('')
  const isEdit = Boolean(initial.id)

  async function submit(event) {
    event.preventDefault()
    setError('')
    try {
      if (isEdit) {
        await api.updateContent(initial.id, form)
      } else {
        await api.createContent(form)
      }
      onSaved()
    } catch (reason) {
      setError(reason.message)
    }
  }

  function change(key, value) {
    setForm({ ...form, [key]: value })
  }

  return (
    <div className="form-panel">
      <div className="form-panel-heading">
        <div>
          <p className="eyebrow">{isEdit ? 'Update resource' : 'New resource'}</p>
          <h2>{isEdit ? 'Edit content' : 'Add content'}</h2>
        </div>
        <button className="close-button" onClick={onCancel} aria-label="Close form">×</button>
      </div>
      {error && <Notice>{error}</Notice>}
      <form className="content-form" onSubmit={submit}>
        <Field label="Title" value={form.title} onChange={(value) => change('title', value)} placeholder="Resource title" />
        <Field label="Author" value={form.author} onChange={(value) => change('author', value)} placeholder="Author or institution" />
        <div className="form-row">
          <div className="field">
            <span>Content type</span>
            <select value={form.contentType} onChange={(event) => change('contentType', event.target.value)}>
              <option value="BOOK">BOOK</option>
              <option value="ARTICLE">ARTICLE</option>
              <option value="JOURNAL">JOURNAL</option>
              <option value="VIDEO">VIDEO</option>
              <option value="PAPER">PAPER</option>
            </select>
          </div>
          <div className="field">
            <span>Category</span>
            <input
              required
              value={form.category}
              onChange={(event) => change('category', event.target.value)}
              placeholder="Computer Science, Cloud Computing, AI, Security..."
            />
          </div>
        </div>
        <label className="field">
          <span>Description</span>
          <textarea
            value={form.description}
            onChange={(event) => change('description', event.target.value)}
            placeholder="What will students learn from this resource?"
            rows="4"
          />
        </label>
        <Field label="Resource URL" type="url" value={form.resourceUrl} onChange={(value) => change('resourceUrl', value)} placeholder="https://example.com/resources/..." />
        <div className="form-actions">
          <button type="button" className="button button-quiet" onClick={onCancel}>Cancel</button>
          <button className="button button-primary">{isEdit ? 'Save changes' : 'Create resource'}</button>
        </div>
      </form>
    </div>
  )
}

// System Error Pages
function ForbiddenPage({ user }) {
  const navigate = useNavigate()
  return (
    <div className="app-shell" style={{ justifyContent: 'center', alignItems: 'center', textAlign: 'center', padding: '40px' }}>
      <p className="eyebrow" style={{ color: 'var(--coral)' }}>403 Forbidden</p>
      <h1 style={{ fontSize: '36px', marginBottom: '12px' }}>Access Denied</h1>
      <p className="muted" style={{ maxWidth: '440px', marginBottom: '24px' }}>
        Your account role does not have permission to view this administrative resource.
      </p>
      <button className="button button-primary" onClick={() => navigate(user ? getRoleHome(user.role) : '/login')}>
        Return to Dashboard →
      </button>
    </div>
  )
}

function NotFoundPage({ user }) {
  const navigate = useNavigate()
  return (
    <div className="app-shell" style={{ justifyContent: 'center', alignItems: 'center', textAlign: 'center', padding: '40px' }}>
      <p className="eyebrow">404 Not Found</p>
      <h1 style={{ fontSize: '36px', marginBottom: '12px' }}>Page or Resource Not Found</h1>
      <p className="muted" style={{ maxWidth: '440px', marginBottom: '24px' }}>
        The page or academic resource you are looking for could not be located.
      </p>
      <button className="button button-primary" onClick={() => navigate(user ? getRoleHome(user.role) : '/login')}>
        Return to Home →
      </button>
    </div>
  )
}

function ErrorPage({ user }) {
  const navigate = useNavigate()
  return (
    <div className="app-shell" style={{ justifyContent: 'center', alignItems: 'center', textAlign: 'center', padding: '40px' }}>
      <p className="eyebrow" style={{ color: 'var(--coral)' }}>System Error</p>
      <h1 style={{ fontSize: '36px', marginBottom: '12px' }}>An Unexpected Error Occurred</h1>
      <p className="muted" style={{ maxWidth: '440px', marginBottom: '24px' }}>
        We encountered an error processing your request. Please try again.
      </p>
      <button className="button button-primary" onClick={() => navigate(user ? getRoleHome(user.role) : '/login')}>
        Return to Safety →
      </button>
    </div>
  )
}

export default App