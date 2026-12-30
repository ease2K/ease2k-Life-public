import { useCallback, useState, type FormEvent } from 'react'
import { ShopFields, ShopPhotos, readProfile, empty, type Category, type Profile } from '../../../../review-web/src/components/merchant/ShopFields'
import { prepareImage } from '../../../../review-web/src/utils/imageUpload'
import { uploadPhotos } from '../../../../review-web/src/utils/postDraft'
import '../../../../review-web/src/pages/user/merchant-form.css'
import { ErrorNotice, useOperation, useResource } from '../../components/common/ui'
import { merchantApi } from './merchantApi'

export type Merchant = {
  username: string; phone: string; state: -1 | 0 | 2 | 3; reason?: string; shopId?: number; profile?: Profile
}

export function ShopEditor({ token, me, done, cancel }: {
  token: string; me: Merchant; done: () => void; cancel: () => void
}) {
  // 审核通过后用打开表单时的资料检测并发修改，驳回时从原申请重新填写。
  const [original] = useState(me.profile ?? empty)
  const [existing, setExisting] = useState(() => original.images.split(',').filter(Boolean))
  const [files, setFiles] = useState<File[]>([])
  const [photoError, setPhotoError] = useState('')
  const [uploaded] = useState(() => new WeakMap<File, string>())
  const [locating, setLocating] = useState(false)
  const categories = useResource(useCallback((signal: AbortSignal) =>
    merchantApi<Category[]>(token, 'categories', { signal }), [token]))
  const save = useOperation()
  const approved = me.state === 0

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (locating || save.busy) return
    setPhotoError('')
    const data = new FormData(event.currentTarget)
    void save.run(async () => {
      const value = readProfile(data)
      const added = await uploadPhotos(files, uploaded, async file => {
        const body = new FormData()
        body.append('file', await prepareImage(file, 'blog'))
        return merchantApi<string>(token, 'upload', { method: 'POST', body })
      })
      value.images = [...existing, ...added].join(',')
      if (value.images.length > 1024) throw Error('图片地址总长度超限，请移除部分照片。')
      if (approved) await merchantApi(token, 'profile', { method: 'PUT', body: { original, value } })
      else await merchantApi(token, 'submit', { method: 'POST', body: value })
    }, done)
  }

  return <form className="form shop-form" onSubmit={submit}>
    <header>
      <h1>{approved ? '编辑店铺资料' : me.state === 3 ? '重新申请开店' : '填写店铺资料'}</h1>
      {me.state === -1 && <p>商家账号 <strong>{me.username}</strong> 已创建，可随时用注册密码登录并继续申请。</p>}
      {me.state === 3 && <p>驳回原因　{me.reason}</p>}
      <p className="muted">店名在全平台唯一，待审核的店名也会保留。{approved ? '保存后立即更新公开资料。' : '审核通过后公开店铺。'}</p>
    </header>
    {categories.loading && <p role="status">正在读取经营分类…</p>}
    <ErrorNotice message={categories.error || (categories.data?.length === 0 ? '暂无可用分类。' : '')} retry={categories.reload} />
    {!!categories.data?.length && <>
      <ShopFields original={original} categories={categories.data} disabled={save.busy} locating={locating} setLocating={setLocating} />
      <ShopPhotos existing={existing} files={files} setExisting={setExisting} setFiles={setFiles} onError={setPhotoError} disabled={save.busy} />
      <ErrorNotice message={photoError} />
      <ErrorNotice message={save.error} />
    </>}
    <footer className="form-actions">
      {me.state !== -1 && <button type="button" className="button" disabled={save.busy} onClick={cancel}>取消</button>}
      <button className="button primary" disabled={!categories.data?.length || locating || save.busy}>
        {save.busy ? '正在保存…' : approved ? '保存资料' : '提交审核'}
      </button>
    </footer>
  </form>
}
