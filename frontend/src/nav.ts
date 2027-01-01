import type { Component } from 'vue'
import {
  Aim,
  Briefcase,
  ChatLineRound,
  CircleCheck,
  Collection,
  Memo,
  Microphone,
  Setting,
  Suitcase,
  User,
} from '@element-plus/icons-vue'

export interface NavItem {
  to: string
  label: string
  icon: Component
}

/** 顶栏与抽屉共用的导航项；顺序即顶栏从左到右的顺序 */
export const NAV_ITEMS: NavItem[] = [
  { to: '/chat', label: '对话', icon: ChatLineRound },
  { to: '/jobs', label: '找岗位', icon: Suitcase },
  { to: '/match', label: '岗位匹配', icon: Aim },
  { to: '/applications', label: '投递看板', icon: Briefcase },
  { to: '/approvals', label: '审批中心', icon: CircleCheck },
  { to: '/profile', label: '求职画像', icon: User },
  { to: '/interview', label: '面试模拟', icon: Microphone },
  { to: '/knowledge', label: '知识库', icon: Collection },
  { to: '/memories', label: '长期记忆', icon: Memo },
  { to: '/account', label: '账号', icon: Setting },
]

/** 抽屉与页脚用的分组（工作区 / 求职准备 / 账户） */
export const NAV_GROUPS = [
  { title: '工作区', items: NAV_ITEMS.slice(0, 5) },
  { title: '求职准备', items: NAV_ITEMS.slice(5, 8) },
  { title: '账户', items: NAV_ITEMS.slice(8) },
]
