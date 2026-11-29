const baseUrl = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8000').replace(/\/$/, '')
const authUrl = (import.meta.env.VITE_AUTH_API_URL || baseUrl).replace(/\/$/, '')
const contentUrl = (import.meta.env.VITE_CONTENT_API_URL || baseUrl).replace(/\/$/, '')
const accessUrl = (import.meta.env.VITE_ACCESS_API_URL || baseUrl).replace(/\/$/, '')
const usageUrl = (import.meta.env.VITE_USAGE_API_URL || baseUrl).replace(/\/$/, '')

function authHeaders() {
  const token = localStorage.getItem('dkp_token')
  return token ? { Authorization: `Bearer ${token}` } : {}
}

async function request(url, options = {}) {
  const response = await fetch(url, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      ...authHeaders(),
      ...options.headers
    }
  })

  if (!response.ok) {
    let details = {}
    try {
      details = await response.json()
    } catch {
      // Keep the status message when the service does not return JSON.
    }
    const validation = details.messages && Object.values(details.messages).join(' ')
    throw new Error(validation || details.message || details.error || `Request failed (${response.status})`)
  }

  return response.status === 204 ? null : response.json()
}

export const api = {
  // Auth Service endpoints
  login: (payload) => request(`${authUrl}/api/auth/login`, { method: 'POST', body: JSON.stringify(payload) }),
  demoLogin: (role) => request(`${authUrl}/api/auth/demo-login`, { method: 'POST', body: JSON.stringify({ role }) }),
  register: (payload) => request(`${authUrl}/api/auth/register`, { method: 'POST', body: JSON.stringify(payload) }),
  validateToken: (token) => request(`${authUrl}/api/auth/validate`, {
    headers: token ? { Authorization: `Bearer ${token}` } : {}
  }),
  forgotPassword: (payload) => request(`${authUrl}/api/auth/forgot-password`, { method: 'POST', body: JSON.stringify(payload) }),
  resetPassword: (payload) => request(`${authUrl}/api/auth/reset-password`, { method: 'POST', body: JSON.stringify(payload) }),
  getProfile: (userId) => request(`${authUrl}/api/auth/profile/${userId}`),
  updateProfile: (userId, payload) => request(`${authUrl}/api/auth/profile/${userId}`, { method: 'PUT', body: JSON.stringify(payload) }),
  getUsers: () => request(`${authUrl}/api/auth/users`),
  updateUserRole: (userId, role) => request(`${authUrl}/api/auth/users/${userId}/role`, { method: 'PUT', body: JSON.stringify({ role }) }),
  deleteUser: (userId) => request(`${authUrl}/api/auth/users/${userId}`, { method: 'DELETE' }),
  getAuthStats: () => request(`${authUrl}/api/auth/stats`),

  // Content Service endpoints
  listContent: () => request(`${contentUrl}/api/content`),
  searchContent: (keyword) => request(`${contentUrl}/api/content/search?keyword=${encodeURIComponent(keyword)}`),
  getContent: (id) => request(`${contentUrl}/api/content/${id}`),
  createContent: (payload) => request(`${contentUrl}/api/content`, { method: 'POST', body: JSON.stringify(payload) }),
  updateContent: (id, payload) => request(`${contentUrl}/api/content/${id}`, { method: 'PUT', body: JSON.stringify(payload) }),
  deleteContent: (id) => request(`${contentUrl}/api/content/${id}`, { method: 'DELETE' }),

  // Access Service endpoints
  checkAccess: (userId, contentId) => request(`${accessUrl}/api/access/check/${userId}/${contentId}`),
  grantAccess: (payload) => request(`${accessUrl}/api/access/grant`, { method: 'POST', body: JSON.stringify(payload) }),
  requestAccess: (payload) => request(`${accessUrl}/api/access/request`, { method: 'POST', body: JSON.stringify(payload) }),
  approveAccess: (id) => request(`${accessUrl}/api/access/approve/${id}`, { method: 'PUT' }),
  rejectAccess: (id) => request(`${accessUrl}/api/access/reject/${id}`, { method: 'PUT' }),
  getUserPermissions: (userId) => request(`${accessUrl}/api/access/user/${userId}`),
  getAllPermissions: () => request(`${accessUrl}/api/access`),
  revokeAccess: (id) => request(`${accessUrl}/api/access/${id}`, { method: 'DELETE' }),
  getAccessStats: () => request(`${accessUrl}/api/access/stats`),

  // Usage Service endpoints
  recordUsage: (payload) => request(`${usageUrl}/api/usage/record`, { method: 'POST', body: JSON.stringify(payload) }),
  getUserUsageHistory: (userId) => request(`${usageUrl}/api/usage/history/${userId}`),
  getUserUsageStats: (userId) => request(`${usageUrl}/api/usage/stats/${userId}`),
  getAllUsage: () => request(`${usageUrl}/api/usage`),
  getContentUsage: (contentId) => request(`${usageUrl}/api/usage/content/${contentId}`),
  getPlatformUsageStats: () => request(`${usageUrl}/api/usage/stats`)
}