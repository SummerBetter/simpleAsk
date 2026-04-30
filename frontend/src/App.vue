<script setup>
import { ref, computed, nextTick, onMounted, watch } from 'vue'
import { marked } from 'marked'
import DOMPurify from 'dompurify'
import {
  listConversations, createConversation, getConversation,
  deleteConversation, getModels, chatSync, chatStream
} from './api/index.js'

const STORAGE_KEY = 'simpleask_prefs'

function loadPrefs() {
  try {
    return JSON.parse(localStorage.getItem(STORAGE_KEY)) || {}
  } catch { return {} }
}

function savePrefs(obj) {
  const prefs = { ...loadPrefs(), ...obj }
  localStorage.setItem(STORAGE_KEY, JSON.stringify(prefs))
}

const conversations = ref([])
const currentConv = ref(null)
const messages = ref([])
const models = ref([])
const input = ref('')
const streamEnabled = ref(loadPrefs().streamEnabled ?? true)
const loading = ref(false)
const thinking = ref(false)
const sidebarOpen = ref(true)
const msgList = ref(null)
const abortController = ref(null)
const initError = ref('')
const modelDropdownOpen = ref(false)

// 每个对话独立的模型选择: { convId: modelName }
const convModelMap = ref(loadPrefs().convModelMap || {})
const globalDefaultModel = ref(loadPrefs().globalModel || '')

// 当前对话使用的模型
const currentModel = computed(() => {
  if (!currentConv.value) return globalDefaultModel.value || models.value[0] || ''
  return convModelMap.value[currentConv.value.id] || globalDefaultModel.value || models.value[0] || ''
})

marked.setOptions({ breaks: true })

function renderMarkdown(text) {
  return DOMPurify.sanitize(marked.parse(text || ''))
}

function abortStream() {
  if (abortController.value) {
    abortController.value.abort()
    abortController.value = null
  }
}

function scrollToBottom() {
  nextTick(() => {
    if (msgList.value) {
      msgList.value.scrollTop = msgList.value.scrollHeight
    }
  })
}

watch(() => messages.value.length, scrollToBottom)
watch(streamEnabled, (v) => savePrefs({ streamEnabled: v }))
watch(convModelMap, (v) => savePrefs({ convModelMap: v }), { deep: true })

onMounted(async () => {
  const prefs = loadPrefs()

  try {
    const [convs, modelList] = await Promise.all([
      listConversations(),
      getModels()
    ])
    conversations.value = convs
    models.value = modelList

    // 恢复全局默认模型
    if (prefs.globalModel && modelList.includes(prefs.globalModel)) {
      globalDefaultModel.value = prefs.globalModel
    } else if (modelList.length > 0) {
      globalDefaultModel.value = modelList[0]
    }

    // 恢复每个会话的模型映射
    if (prefs.convModelMap) {
      convModelMap.value = prefs.convModelMap
    }

    if (convs.length > 0) {
      await selectConversation(convs[0].id)
    }
  } catch (e) {
    initError.value = '初始化失败，请确认后端服务已启动: ' + e.message
  }
})

function chooseModel(model) {
  if (!currentConv.value) {
    globalDefaultModel.value = model
    savePrefs({ globalModel: model })
  } else {
    convModelMap.value = { ...convModelMap.value, [currentConv.value.id]: model }
  }
  modelDropdownOpen.value = false
}

async function selectConversation(id) {
  abortStream()
  loading.value = false
  thinking.value = false
  modelDropdownOpen.value = false
  try {
    const data = await getConversation(id)
    currentConv.value = data.conversation
    messages.value = data.messages
    scrollToBottom()
  } catch (e) {
    console.error('加载会话失败:', e)
  }
}

async function newConversation() {
  abortStream()
  loading.value = false
  thinking.value = false
  modelDropdownOpen.value = false
  try {
    const conv = await createConversation()
    conversations.value.unshift(conv)
    currentConv.value = conv
    messages.value = []
  } catch (e) {
    console.error('创建会话失败:', e)
  }
}

async function removeConversation(id) {
  abortStream()
  try {
    await deleteConversation(id)
    conversations.value = conversations.value.filter(c => c.id !== id)
    // 清理该会话的模型记录
    const newMap = { ...convModelMap.value }
    delete newMap[id]
    convModelMap.value = newMap

    if (currentConv.value?.id === id) {
      currentConv.value = null
      messages.value = []
      thinking.value = false
      modelDropdownOpen.value = false
      if (conversations.value.length > 0) {
        await selectConversation(conversations.value[0].id)
      }
    }
  } catch (e) {
    console.error('删除会话失败:', e)
  }
}

async function send() {
  const text = input.value.trim()
  if (!text || loading.value || !currentConv.value) return
  input.value = ''
  loading.value = true

  messages.value.push({ role: 'user', content: text })
  scrollToBottom()

  const model = currentModel.value

  if (streamEnabled.value) {
    await sendStream(text, model)
  } else {
    await sendSync(text, model)
  }

  try {
    const idx = conversations.value.findIndex(c => c.id === currentConv.value.id)
    if (idx !== -1) {
      const data = await getConversation(currentConv.value.id)
      conversations.value[idx] = data.conversation
    }
  } catch (e) {
    console.error('刷新会话信息失败:', e)
  }
  loading.value = false
}

async function sendSync(text, model) {
  try {
    const data = await chatSync(currentConv.value.id, text, model)
    messages.value.push({ role: 'assistant', content: data.content, model })
    scrollToBottom()
  } catch (e) {
    messages.value.push({ role: 'assistant', content: '请求失败: ' + e.message, model })
  }
}

async function sendStream(text, model) {
  thinking.value = true
  scrollToBottom()

  const controller = new AbortController()
  abortController.value = controller

  try {
    const resp = await chatStream(currentConv.value.id, text, model, controller.signal)

    if (!resp.ok) {
      throw new Error(`HTTP ${resp.status}: ${resp.statusText}`)
    }

    const reader = resp.body.getReader()
    const decoder = new TextDecoder()

    messages.value.push({ role: 'assistant', content: '', model })
    thinking.value = false
    scrollToBottom()
    const idx = messages.value.length - 1

    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      messages.value[idx].content += decoder.decode(value, { stream: true })
      scrollToBottom()
    }
  } catch (e) {
    thinking.value = false
    if (e.name !== 'AbortError') {
      messages.value.push({ role: 'assistant', content: '请求失败: ' + e.message, model })
    }
  } finally {
    if (abortController.value === controller) {
      abortController.value = null
    }
  }
}

function handleKeydown(e) {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    send()
  }
}
</script>

<template>
  <div class="layout">
    <aside class="sidebar" :class="{ collapsed: !sidebarOpen }">
      <div class="sidebar-header">
        <span class="logo-text">SimpleAsk</span>
        <span class="logo-sub">AI 对话平台</span>
      </div>
      <button class="btn-new" @click="newConversation">
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round"><line x1="12" y1="5" x2="12" y2="19"/><line x1="5" y1="12" x2="19" y2="12"/></svg>
        <span>新对话</span>
      </button>
      <div class="conv-list">
        <div
          v-for="(conv, index) in conversations" :key="conv.id"
          class="conv-item"
          :class="{ active: currentConv?.id === conv.id }"
          :style="{ animationDelay: `${index * 0.03}s` }"
          @click="selectConversation(conv.id)"
        >
          <svg class="conv-icon" width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M21 15a2 2 0 01-2 2H7l-4 4V5a2 2 0 012-2h14a2 2 0 012 2z"/></svg>
          <span class="conv-title">{{ conv.title }}</span>
          <span v-if="convModelMap[conv.id]" class="conv-model-tag">{{ convModelMap[conv.id] }}</span>
          <button class="btn-del" @click.stop="removeConversation(conv.id)">
            <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round"><line x1="18" y1="6" x2="6" y2="18"/><line x1="6" y1="6" x2="18" y2="18"/></svg>
          </button>
        </div>
        <div v-if="conversations.length === 0" class="empty-convs">
          <svg width="32" height="32" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1" stroke-linecap="round" opacity="0.4"><path d="M21 15a2 2 0 01-2 2H7l-4 4V5a2 2 0 012-2h14a2 2 0 012 2z"/></svg>
          <p>暂无对话</p>
          <p class="empty-hint">点击上方按钮开始</p>
        </div>
      </div>
      <div class="sidebar-footer">
        <div class="footer-item" :class="{ on: streamEnabled }" @click="streamEnabled = !streamEnabled">
          <svg v-if="streamEnabled" width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M2 12h4l3-7 6 14 3-7h4"/></svg>
          <svg v-else width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="6" width="20" height="12" rx="2"/><path d="M12 12h.01"/></svg>
          <span>流式输出{{ streamEnabled ? ' 开' : ' 关' }}</span>
        </div>
      </div>
    </aside>

    <button class="btn-toggle" @click="sidebarOpen = !sidebarOpen" :title="sidebarOpen ? '收起侧栏' : '展开侧栏'">
      <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" :style="{ transform: sidebarOpen ? 'none' : 'rotate(180deg)' }">
        <polyline points="15 18 9 12 15 6"/>
      </svg>
    </button>

    <main class="main">
      <div v-if="initError" class="error-banner">
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/></svg>
        <span>{{ initError }}</span>
      </div>
      <template v-if="currentConv">
        <div class="chat-area">

          <!-- Top toolbar -->
          <div class="chat-toolbar">
            <div class="toolbar-left">
              <h2 class="conv-title-heading">{{ currentConv?.title || '对话' }}</h2>
            </div>

            <div class="toolbar-right">
              <!-- Model pill selector -->
              <div class="model-picker" v-click-outside="() => modelDropdownOpen = false">
                <button class="model-pill-current" @click="modelDropdownOpen = !modelDropdownOpen">
                  <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9.663 17h4.673M12 3v1m6.364 1.636l-.707.707M21 12h-1M4 12H3m3.343-5.657l-.707-.707m2.828 9.9a5 5 0 117.072 0l-.548.547A3.374 3.374 0 0014 18.469V19a2 2 0 11-4 0v-.531c0-.895-.356-1.754-.988-2.386l-.548-.547z"/></svg>
                  <span class="model-label">{{ currentModel }}</span>
                  <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" class="chevron" :class="{ open: modelDropdownOpen }"><polyline points="6 9 12 15 18 9"/></svg>
                </button>
                <transition name="drop">
                  <div v-if="modelDropdownOpen" class="model-dropdown">
                    <div class="dropdown-header">选择模型</div>
                    <button
                      v-for="m in models" :key="m"
                      class="model-option"
                      :class="{ active: m === currentModel }"
                      @click="chooseModel(m)"
                    >
                      <div class="model-option-left">
                        <span class="model-name">{{ m }}</span>
                      </div>
                      <svg v-if="m === currentModel" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"/></svg>
                      <div v-else class="model-radio"></div>
                    </button>
                  </div>
                </transition>
              </div>
            </div>
          </div>

          <!-- Messages -->
          <div class="msg-list" ref="msgList">
            <div v-for="(msg, i) in messages" :key="i" class="msg-row" :class="msg.role" :style="{ animationDelay: `${i * 0.04}s` }">
              <div class="msg-bubble">
                <div v-if="msg.role === 'assistant'" class="msg-avatar">
                  <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9.663 17h4.673M12 3v1m6.364 1.636l-.707.707M21 12h-1M4 12H3m3.343-5.657l-.707-.707m2.828 9.9a5 5 0 117.072 0l-.548.547A3.374 3.374 0 0014 18.469V19a2 2 0 11-4 0v-.531c0-.895-.356-1.754-.988-2.386l-.548-.547z"/></svg>
                </div>
                <div class="msg-content">
                  <div class="msg-text" v-html="renderMarkdown(msg.content)"></div>
                  <div v-if="msg.model" class="msg-meta">
                    <span class="meta-model">{{ msg.model }}</span>
                  </div>
                </div>
              </div>
            </div>

            <div v-if="thinking" class="msg-row assistant">
              <div class="msg-bubble thinking-bubble">
                <div class="msg-avatar">
                  <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9.663 17h4.673M12 3v1m6.364 1.636l-.707.707M21 12h-1M4 12H3m3.343-5.657l-.707-.707m2.828 9.9a5 5 0 117.072 0l-.548.547A3.374 3.374 0 0014 18.469V19a2 2 0 11-4 0v-.531c0-.895-.356-1.754-.988-2.386l-.548-.547z"/></svg>
                </div>
                <div class="msg-content">
                  <div class="thinking-dots">
                    <span></span><span></span><span></span>
                  </div>
                  <span class="thinking-label">思考中...</span>
                </div>
              </div>
            </div>
          </div>

          <!-- Input -->
          <div class="input-area">
            <div class="input-row">
              <textarea
                v-model="input"
                @keydown="handleKeydown"
                placeholder="输入消息，Enter 发送，Shift+Enter 换行"
                :disabled="loading"
                rows="1"
                ref="inputEl"
              ></textarea>
              <button class="btn-send" @click="send" :disabled="loading || !input.trim()">
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"><line x1="22" y1="2" x2="11" y2="13"/><polygon points="22 2 15 22 11 13 2 9 22 2"/></svg>
              </button>
            </div>
          </div>
        </div>
      </template>
      <template v-else>
        <div class="empty-state">
          <div class="empty-glow"></div>
          <div class="empty-icon">
            <svg width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.2" stroke-linecap="round"><path d="M21 15a2 2 0 01-2 2H7l-4 4V5a2 2 0 012-2h14a2 2 0 012 2z"/></svg>
          </div>
          <p class="empty-title">开始新的对话</p>
          <p class="empty-sub">在侧栏创建对话，选择模型，开始探索</p>
        </div>
      </template>
    </main>
  </div>
</template>
