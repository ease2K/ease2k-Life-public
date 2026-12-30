export type Kind = 'blogs' | 'comments' | 'shops'
export const labels = { shops: ['已通过', '', '待审核', '已驳回'], blogs: ['展示中', '已隐藏', '待审核', '已驳回'], comments: ['正常', '被举报', '已隐藏'] }

// 独立注册的申请不关联顾客编号，联系电话仅在审核详情中展示。
export function applicant(kind: Kind, row: { authorId?: number; merchantUsername?: string }) {
  if (kind === 'shops' && row.merchantUsername) return '商家账号 ' + row.merchantUsername
  if (row.authorId == null) return '账号信息缺失'
  return (kind === 'shops' ? '顾客账号 #' : '作者 #') + row.authorId
}

// 评论的状态 1 仍需裁定，作者删除的状态 3 不允许恢复。
export function actions(kind: Kind, state: number) {
  // 新店申请仅待审时允许处理，已通过的店铺由目录管理。
  if (kind === 'shops' && state !== 2) return []
  if (state === 0) return [{ hide: true, title: '隐藏' }]
  if (kind === 'comments' && state === 1) return [{ hide: false, title: '通过' }, { hide: true, title: '隐藏' }]
  if (kind !== 'comments' && state === 2) return [{ hide: false, title: '通过' }, { hide: true, title: '驳回' }]
  if (state === (kind === 'blogs' ? 1 : 2)) return [{ hide: false, title: '恢复' }]
  return []
}

export function queuePath(kind: Kind, state: string, keyword: string, page: number) {
  const query = new URLSearchParams({ state, keyword: keyword.trim(), page: String(page) })
  return '/platform/moderation/' + kind + '?' + query
}

// 本地图片仅识别点评上传目录和两张内置封面，外链由审核人主动加载。
export function previewSource(raw: string, origin: string) {
  if (/^\/(wuhan|tianjin)\.svg$/.test(raw)) return origin + raw
  if (/^\/(imgs\/)?blogs\/[\w/-]+\.(png|jpe?g|webp|gif)$/i.test(raw)) {
    return origin + (raw.startsWith('/imgs/') ? raw : '/imgs' + raw)
  }
  try {
    const url = new URL(raw)
    if (url.protocol === 'https:' && !url.username && !url.password) return url.href
  } catch {
    // 旧数据中无法解析的路径仅展示原文。
  }
  return null
}
