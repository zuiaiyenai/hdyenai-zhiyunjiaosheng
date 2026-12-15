export const NAV_ITEMS = [
  ['home', '首页'],
  ['voices', '文本转语音'],
  ['clone', '声音克隆'],
  ['providers', '方言与复刻'],
  ['assist', '语音辅助'],
  ['teacher', '教师辅助工具'],
  ['courseware', '课件工作台'],
  ['speaking', '口语练习'],
  ['dialogue', '情景对话'],
  ['realtime', '实时识别'],
  ['tasks', '任务中心'],
  ['report', '学习报告'],
  ['profile', '个人中心']
]

export function canAccessPage(page, role) {
  if (page === 'tasks') return role === 'ADMIN'
  if (page === 'profile') return Boolean(role)
  return true
}

export function navigationForRole(role) {
  return NAV_ITEMS.filter(([page]) => canAccessPage(page, role))
}
