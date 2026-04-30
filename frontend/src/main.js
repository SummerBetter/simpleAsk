import { createApp } from 'vue'
import App from './App.vue'
import './style.css'

const app = createApp(App)

app.directive('click-outside', {
  mounted(el, binding) {
    el.__clickOutside = (e) => {
      if (!(el === e.target || el.contains(e.target))) {
        binding.value(e)
      }
    }
    document.addEventListener('click', el.__clickOutside)
  },
  unmounted(el) {
    document.removeEventListener('click', el.__clickOutside)
  }
})

app.mount('#app')
