import axios from 'axios'

const api = axios.create({ baseURL: '/api' })

export function listConversations() {
  return api.get('/conversations').then(r => r.data)
}

export function createConversation() {
  return api.post('/conversations').then(r => r.data)
}

export function getConversation(id) {
  return api.get(`/conversations/${id}`).then(r => r.data)
}

export function deleteConversation(id) {
  return api.delete(`/conversations/${id}`)
}

export function getModels() {
  return api.get('/models').then(r => r.data.models)
}

export function chatSync(conversationId, message, model) {
  return api.post('/chat', { conversationId, message, model, stream: false }).then(r => r.data)
}

export function chatStream(conversationId, message, model, signal) {
  return fetch('/api/chat/stream', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ conversationId, message, model, stream: true }),
    signal
  })
}
