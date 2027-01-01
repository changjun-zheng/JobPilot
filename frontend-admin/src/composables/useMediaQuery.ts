import { onMounted, onUnmounted, ref } from 'vue'

/**
 * 响应式断点：只在客户端挂载后取值。
 * 用途是「窄屏换一种结构」（如表格换成卡片列表），纯样式变化仍交给 CSS。
 * 与用户端 frontend/src/composables/useMediaQuery.ts 同源，改一处记得同步另一处。
 */
export function useMediaQuery(query: string) {
  const matches = ref(false)
  let mql: MediaQueryList | undefined

  const update = (event: MediaQueryList | MediaQueryListEvent) => {
    matches.value = event.matches
  }

  onMounted(() => {
    mql = window.matchMedia(query)
    update(mql)
    mql.addEventListener('change', update)
  })

  onUnmounted(() => {
    mql?.removeEventListener('change', update)
  })

  return matches
}
