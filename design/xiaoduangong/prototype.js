const assets = './assets/'
const schoolNames = ['北京大学', '清华大学', '复旦大学']
const posts = [
  { id: 'headphones', kind: 'item', title: '索尼头戴式降噪耳机', category: '数码', amount: 180, time: '18 分钟前', image: 'headphones.webp', body: '自习用的降噪耳机，功能正常，耳罩有轻微使用痕迹。附收纳包，可约时间当面试用。' },
  { id: 'books', kind: 'item', title: '高数教材和习题集', category: '教材', amount: 22, time: '42 分钟前', image: 'books.webp', body: '换课后用不上了。教材有少量笔记，习题集基本空白，可以在图书馆附近取。' },
  { id: 'video', kind: 'skill', title: '找同学剪一条社团招新视频', category: '视频剪辑', amount: 80, time: '36 分钟前', body: '已有活动素材和参考片，想剪一条 45 秒左右的竖屏短视频。周五前交初版，可先沟通风格和修改次数。' },
  { id: 'ppt', kind: 'skill', title: '求帮忙排一套社团路演 PPT', category: 'PPT 排版', amount: 60, time: '2 小时前', body: '已有十页内容，想统一标题、图表和页面布局。可先看提纲再商量工期。' },
  { id: 'desk-lamp', kind: 'wanted', title: '想收一盏宿舍台灯', category: '生活', amount: 35, time: '3 小时前', body: '光线柔和、能调亮度就好。晚饭后方便在校内自取。' }
].map(post => ({ ...post, school: schoolNames[0] }))
const tabs = [['home', 'home', '逛校园'], ['find', 'search', '找同学'], ['publish', 'plus', '发布'], ['me', 'person', '我的']]
const publishKinds = [
  ['item', '出闲置', '把用不上的好物留给同学'],
  ['wanted', '找物品', '让同学知道你想收什么'],
  ['skill', '找人帮忙', '说清任务、时间和预算']
]
const kinds = { item: '闲置', wanted: '找物品', skill: '找技能' }
const state = { page: 'home', school: schoolNames[0], kind: 'all', term: '', category: '全部', saved: new Set(), unread: true }
const view = document.querySelector('#app-view')
const navigation = document.querySelector('#tabs')
const panel = document.querySelector('#panel')
const toast = document.querySelector('#toast')
const screens = {
  home: homePage, find: findPage, search: searchPage, publish: publishPage,
  form: formPage, detail: detailPage, notifications: notificationsPage, me: profilePage, saved: savedPage
}
let toastTimer

function escapeHTML(value) {
  return String(value).replace(/[&<>"']/g, ch => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[ch])
}

function icon(name) {
  return `<img class="icon" src="${assets}icon-${name}.png" alt="">`
}

function headline(title) {
  return `<header class="topbar"><button class="back-button" data-action="back" aria-label="返回"></button><h1>${title}</h1></header>`
}

function schoolPosts() {
  return posts.filter(post => post.school === state.school)
}

function postCard(post) {
  const title = escapeHTML(post.title)
  if (post.kind === 'item') {
    const photo = post.image
      ? `<img src="${assets + post.image}" alt="" loading="lazy" width="164" height="118">`
      : '<div class="photo-placeholder" aria-hidden="true"></div>'
    return `<button class="item-card" data-post="${post.id}">${photo}
      <span class="item-card-body"><strong>${title}</strong><span class="price">¥${post.amount}</span>
      <span class="meta">${post.time}</span></span></button>`
  }
  return `<button class="demand-card" data-post="${post.id}">
    <span class="card-kicker">${kinds[post.kind]} · ${escapeHTML(post.category)}</span>
    <h3>${title}</h3><span class="card-meta"><span>${post.time}</span>
    <span class="price">预算 ¥${post.amount} 内</span></span></button>`
}

function emptyState(title, description, action = '') {
  return `<div class="empty"><img src="${assets}empty.webp" alt="" width="120" height="105">
    <h2>${title}</h2><p>${description}</p>${action}</div>`
}

function homePage() {
  const all = schoolPosts()
  const demand = all.find(post => post.kind !== 'item')
  const items = all.filter(post => post.kind === 'item').slice(0, 2)
  return `<div class="screen">
    <header class="mast"><div class="mast-main"><img src="${assets}logo.webp" alt=""><strong>小短弓</strong></div>
      <div class="mast-actions"><button class="school" data-action="school">${state.school}<span class="chevron"></span></button>
      <button class="icon-button" data-go="notifications" aria-label="${state.unread ? '通知，有未读' : '通知'}">${icon('bell')}${state.unread ? '<span class="badge-dot"></span>' : ''}</button></div>
    </header>
    <button class="search-trigger" data-go="search">${icon('search')}搜本校闲置，如耳机、高数教材</button>
    <section class="hero"><h1>拉满小短弓，<br>亮出你的本事</h1><img src="${assets}hero.webp" alt="" width="196" height="150"></section>
    <div class="section-head"><h2>同学正在找</h2><button class="text-button" data-go="find">去看看 ›</button></div>
    ${demand ? postCard(demand) : '<p class="body-copy">本校暂时还没有需求帖。</p>'}
    <div class="section-head"><h2>同学刚发布</h2><button class="text-button" data-go="search">更多闲置 ›</button></div>
    ${items.length ? `<div class="item-grid">${items.map(postCard).join('')}</div>` : '<p class="body-copy">本校暂时还没有闲置帖。</p>'}
  </div>`
}

function findPage() {
  const all = schoolPosts().filter(post => post.kind !== 'item')
  const results = state.kind === 'all' ? all : all.filter(post => post.kind === state.kind)
  const filters = [['all', '全部'], ['wanted', '找物品'], ['skill', '找技能']]
  return `<div class="screen">${headline('找同学')}
    <p class="body-copy">${state.school} · 同学们正在找物品、找人帮忙。</p>
    <div class="chips" aria-label="需求类型">${filters.map(([key, title]) => `<button class="chip" data-kind="${key}" aria-pressed="${state.kind === key}">${title}</button>`).join('')}</div>
    ${results.length ? `<div class="stack">${results.map(postCard).join('')}</div>` :
      emptyState('暂时没有需求帖', '有想找的东西或想请同学帮忙的事，可以发出来。', '<button class="primary" data-go="publish">发布需求</button>')}
  </div>`
}

function searchPage() {
  const term = state.term.toLowerCase()
  const results = schoolPosts().filter(post => post.kind === 'item' &&
    (state.category === '全部' || post.category === state.category) &&
    (!term || `${post.title} ${post.category} ${post.body}`.toLowerCase().includes(term)))
  return `<div class="screen">${headline('搜索闲置')}
    <form class="search-form" id="search-form">
      <label class="search-box">${icon('search')}<input name="term" type="search" aria-label="搜本校闲置" placeholder="搜本校闲置" value="${escapeHTML(state.term)}"></label>
      <button class="primary" type="submit">搜索</button>
      <button class="icon-button" type="button" data-action="filters" aria-label="筛选">${icon('filter')}</button>
    </form>
    <div class="section-head"><h2>${term ? '搜索结果' : '本校闲置'}</h2><span class="meta">${state.category === '全部' ? '' : escapeHTML(state.category) + ' · '}${results.length} 件</span></div>
    ${results.length ? `<div class="item-grid">${results.map(postCard).join('')}</div>` :
      emptyState('暂时没找到', '让同学知道你在找什么。', '<button class="primary" data-form="wanted" data-prefill>发布需求</button>')}
  </div>`
}

function publishPage() {
  return `<div class="screen">${headline('发布')}
    <p class="body-copy">你想让同学看到什么？</p>
    <div class="chooser">${publishKinds.map(([kind, title, description]) => `<button class="choice" data-form="${kind}"><img src="${assets}publish-${kind}.webp" alt="" width="58" height="58"><span><strong>${title}</strong>${description}</span></button>`).join('')}</div>
  </div>`
}

function formPage() {
  const [kind, heading] = publishKinds.find(([key]) => key === state.formKind)
  const item = kind === 'item'
  const options = kind === 'skill' ? ['PPT 排版', '视频剪辑', '其他技能'] : ['数码', '教材', '生活', '其他']
  const draft = state.draft || {}
  const deliveryOptions = ['校内面交', '与对方确认交付地点']
  return `<div class="screen">${headline(heading)}
    <form class="form" id="publish-form">
      <label>${item ? '物品名称' : '需求标题'}<input name="title" required maxlength="40" value="${escapeHTML(draft.title ?? state.prefill ?? '')}" placeholder="${kind === 'skill' ? '例如：找人剪社团招新视频' : '简短写清楚是什么'}"></label>
      <label>分类<select name="category">${options.map(option => `<option ${option === draft.category ? 'selected' : ''}>${option}</option>`).join('')}</select></label>
      <label>${item ? '参考价（元）' : '预算上限（元）'}<input name="amount" required type="number" inputmode="decimal" min="0.1" step="0.01" value="${escapeHTML(draft.amount ?? '')}" placeholder="0.00"></label>
      <label>${item ? '物品说明' : '需求说明'}<textarea name="body" required maxlength="500" placeholder="${kind === 'skill' ? '说明要做什么、什么时候需要' : '写下能帮同学判断的信息'}">${escapeHTML(draft.body ?? '')}</textarea></label>
      <label>交付方式<select name="delivery">${deliveryOptions.map(option => `<option ${option === draft.delivery ? 'selected' : ''}>${option}</option>`).join('')}</select></label>
      <p class="form-hint">演示表单。正式发布时需按页面提示补充真实联系方式等信息。</p>
      <button class="primary" type="submit">预览这条帖子</button>
    </form>
  </div>`
}

function detailPage() {
  const { current: post } = state
  const item = post.kind === 'item'
  const saved = state.saved.has(post.id)
  return `<div class="screen with-toolbar">${headline(item ? '闲置详情' : '需求详情')}
    ${item && post.image ? `<img class="detail-photo" src="${assets + post.image}" alt="${escapeHTML(post.title)}" width="350" height="292">` : ''}
    <div class="detail-intro ${item ? '' : 'cover'}">
      <p class="card-kicker">${kinds[post.kind]} · ${escapeHTML(post.category)}</p>
      <h2>${escapeHTML(post.title)}</h2>
      <p class="price">${item ? '参考价 ¥' : '预算 ¥'}${post.amount}${item ? '' : ' 内'}</p>
      <p class="meta">${post.school} · ${post.time}</p>
    </div>
    <div class="detail-note"><h3>${item ? '关于这件闲置' : '需求说明'}</h3><p class="body-copy">${escapeHTML(post.body)}</p></div>
    <div class="detail-actions">
      ${posts.includes(post) ? `${item ? `<button class="secondary" data-action="save" aria-pressed="${saved}">${saved ? '已收藏' : '收藏'}</button>` : ''}
      <button class="primary" data-action="contact">联系同学</button>` : '<button class="primary" data-action="back">返回继续编辑</button>'}
    </div>
  </div>`
}

function notificationsPage() {
  return `<div class="screen">${headline('通知')}<article class="avatar"><h2>欢迎来到小短弓</h2>
    <p class="body-copy">在「找同学」看看本校有哪些需求，或者发布一条自己的需求。</p>
    <button class="text-button" data-go="find">看看同学在找什么 ›</button></article></div>`
}

function profilePage() {
  return `<div class="screen">${headline('我的')}
    <div class="avatar"><h2>校园访客</h2><p class="meta">${state.school}</p></div>
    <button class="row-button" data-go="publish">发布入口 <span aria-hidden="true">›</span></button>
    <button class="row-button" data-go="saved">我的收藏 <span aria-hidden="true">›</span></button>
    <button class="row-button" data-go="notifications">通知 <span aria-hidden="true">›</span></button>
    <button class="row-button" data-action="school">切换学校 <span aria-hidden="true">›</span></button>
  </div>`
}

function savedPage() {
  const items = posts.filter(post => state.saved.has(post.id))
  return `<div class="screen">${headline('我的收藏')}
    ${items.length ? `<div class="stack">${items.map(postCard).join('')}</div>` : emptyState('还没有收藏', '收藏感兴趣的闲置或需求，方便下次回来找。')}
  </div>`
}

const trail = []

function render({ scroll = true } = {}) {
  view.innerHTML = screens[state.page]()
  navigation.innerHTML = tabs.map(([page, key, label]) => {
    const active = state.page === page || (state.page === 'form' && page === 'publish')
    return `<button data-go="${page}" ${active ? 'class="chosen" aria-current="page"' : ''}>${icon(key)}<span>${label}</span></button>`
  }).join('')
  if (scroll) view.scrollTop = 0
}

function go(page, changes = {}) {
  clearTimeout(toastTimer)
  toast.hidden = true
  if (page !== state.page) trail.push({ page: state.page, current: state.current, formKind: state.formKind, prefill: state.prefill, draft: state.draft })
  Object.assign(state, changes, { page })
  if (page === 'notifications') state.unread = false
  render()
}

function back() {
  clearTimeout(toastTimer)
  toast.hidden = true
  Object.assign(state, trail.pop() || { page: 'home' })
  render()
}

function openPanel(title, content) {
  panel.innerHTML = `<div class="panel-head"><h2 id="panel-title">${title}</h2><form method="dialog"><button aria-label="关闭">×</button></form></div>${content}`
  panel.showModal()
}

function announce(message) {
  clearTimeout(toastTimer)
  toast.textContent = message
  toast.hidden = false
  toastTimer = setTimeout(() => { toast.hidden = true }, 1800)
}

document.querySelector('.app').addEventListener('click', event => {
  const button = event.target.closest('button')
  if (!button) return
  const { go: page, post, action, kind, form, school } = button.dataset
  if (page) go(page)
  if (post) go('detail', { current: posts.find(item => item.id === post) })
  if (form) go('form', { formKind: form, draft: null, prefill: button.hasAttribute('data-prefill') ? state.term : '' })
  if (kind) {
    state.kind = kind
    render({ scroll: false })
    view.querySelector(`[data-kind="${kind}"]`).focus()
  }
  if (school) {
    state.school = school
    panel.close()
    render()
  }
  if (action === 'back') back()
  if (action === 'school') openPanel('选择学校', schoolNames.map(name => `<button class="row-button" data-school="${name}">${name} ${state.school === name ? '✓' : ''}</button>`).join(''))
  if (action === 'filters') openPanel('筛选闲置', `<form id="filter-form"><label>分类<select name="category">${['全部', '数码', '教材', '生活'].map(name => `<option ${name === state.category ? 'selected' : ''}>${name}</option>`).join('')}</select></label><button class="primary" type="submit">查看结果</button></form>`)
  if (action === 'contact') openPanel('联系同学', '<p class="body-copy">正式版在登录后按需展示发帖人提供的联系方式。原型使用样例数据。</p>')
  if (action === 'save') {
    if (state.saved.has(state.current.id)) {
      state.saved.delete(state.current.id)
      announce('已取消收藏')
    } else {
      state.saved.add(state.current.id)
      announce('已加入收藏')
    }
    render({ scroll: false })
    view.querySelector('[data-action="save"]').focus()
  }
})

document.querySelector('.app').addEventListener('submit', event => {
  const data = new FormData(event.target)
  if (event.target.id === 'search-form') {
    event.preventDefault()
    state.term = data.get('term').trim()
    render()
    view.querySelector('input[name="term"]').focus()
  }
  if (event.target.id === 'filter-form') {
    event.preventDefault()
    state.category = data.get('category')
    panel.close()
    render()
  }
  if (event.target.id === 'publish-form') {
    event.preventDefault()
    state.draft = Object.fromEntries(data)
    go('detail', {
      current: {
        kind: state.formKind,
        title: data.get('title').trim(),
        category: data.get('category'),
        amount: Number(data.get('amount')),
        body: data.get('body').trim(),
        school: state.school,
        time: '帖子预览'
      }
    })
  }
})

render()
