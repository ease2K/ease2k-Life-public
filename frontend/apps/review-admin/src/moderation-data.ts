export type Kind = 'blogs' | 'comments'
export const labels = { blogs: ['展示中', '已隐藏'], comments: ['正常', '被举报', '已隐藏'] }

// 评论的状态 1 仍需裁定，作者删除的状态 3 不允许恢复。
export function actions(kind: Kind, state: number) {
  if (state === 0) return [{ hide: true, title: '隐藏' }]
  if (kind === 'comments' && state === 1) return [{ hide: false, title: '通过' }, { hide: true, title: '隐藏' }]
  if (state === labels[kind].length - 1) return [{ hide: false, title: '恢复' }]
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
