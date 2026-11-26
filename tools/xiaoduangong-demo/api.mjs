import {
  categories, demoContact, demoOrders, demoSettlements, demoUserId, makeProduct, makeWanted,
  newFixtures, productLabels, profile, schools, wantedLabels
} from './fixtures.mjs'

const tokenPrefix = 'xiaoduangong-demo-'
const publicConfig = {
  contactPhone: '', contactEmail: '', agreementVersion: 'v1.0', agreementUrl: '', privacyUrl: '',
  aiEnabled: true, feeVisibleToBuyer: false, payTimeoutMinutes: 15, autoConfirmHours: 72, wantedExpireDays: 15
}
const readonly = '演示订单只用于预览。真实支付、结算和售后操作未执行。'
const demo = newFixtures()
const { products, wanted, favorites, notices, subscriptions } = demo
const orders = demoOrders(products)
const settlements = demoSettlements(orders)
let sequence = 2000

function fail(message, code = 1001, status = 400) {
  throw Object.assign(new Error(message), { code, status })
}

function requireData(value, message = '这条演示记录不存在') {
  if (!value) fail(message, 1004, 404)
  return value
}

function findSchool(id) {
  return schools.find(s => s.id === Number(id))
}

function page(list, query) {
  const start = Math.max(0, Math.floor(Number(query.cursor)) || 0)
  const limit = Math.max(1, Math.min(40, Math.floor(Number(query.limit)) || 15))
  const end = start + limit
  const hasMore = end < list.length
  return { list: list.slice(start, end), nextCursor: hasMore ? String(end) : null, hasMore }
}

function visibleProducts(school, query) {
  const word = (query.kw || '').trim().toLowerCase()
  const condition = String(query.condLevels || '').split(',').filter(Boolean)
  const conditionCodes = { NEW: '0', LIKE_NEW: '1', LIGHT_USED: '2', HEAVY_USED: '3' }
  const results = products.filter(p => p.schoolId === school.id && p.status === 'ON_SALE' &&
    (!query.categoryId || p.categoryId === Number(query.categoryId)) &&
    (!word || [p.title, p.description, p.categoryName].some(value => value.toLowerCase().includes(word))) &&
    (!query.priceMin || Number(p.price) >= Number(query.priceMin)) &&
    (!query.priceMax || Number(p.price) <= Number(query.priceMax)) &&
    (!condition.length || condition.includes(p.condLevel) || condition.includes(conditionCodes[p.condLevel])))
  if (query.sort === 'PRICE_ASC') results.sort((a, b) => Number(a.price) - Number(b.price))
  else if (query.sort === 'PRICE_DESC') results.sort((a, b) => Number(b.price) - Number(a.price))
  else results.sort((a, b) => b.createTime.localeCompare(a.createTime))
  return results.map(({ id, title, price, origPrice, cover, condLevel, condText, schoolId, rankTime, createTime }) => ({
    id, title, price, origPrice, cover, condLevel, condText, schoolId, rankTime, createTime, isFavorite: favorites.has(id)
  }))
}

function visibleWanted(school, query, onlyMine) {
  const categoryIds = String(query.categoryId || '').split(',').filter(Boolean).map(Number)
  return wanted.filter(w => w.schoolId === school.id &&
      (onlyMine ? w.isMine : w.status === 'ACTIVE') &&
      (!query.status || w.status === query.status) &&
      (!categoryIds.length || categoryIds.includes(w.categoryId)))
    .sort((a, b) => b.publishAt.localeCompare(a.publishAt))
}

function unread() {
  const byType = { TRADE: 0, SYSTEM: 0, ALERT: 0 }
  for (const notice of notices) {
    if (!notice.isRead) byType[notice.type]++
  }
  return { total: Object.values(byType).reduce((sum, count) => sum + count, 0), byType }
}

function category(id) {
  return requireData(categories.find(c => c.id === Number(id)), '请选择本地演示分类')
}

function price(value) {
  const amount = Number(value)
  if (!Number.isFinite(amount) || amount <= 0) fail('请填写有效金额')
  return amount.toFixed(2)
}

function saveProduct(body, school, existing) {
  const copy = makeProduct({
    id: existing?.id || String(++sequence), title: String(body.title || '').trim(),
    description: String(body.description || ''), categoryId: category(body.categoryId).id, price: price(body.price),
    cover: body.images?.[0] || existing?.cover || '/mk/demo-images/books.webp',
    schoolId: school.id, own: true, status: existing?.status || 'ON_SALE'
  })
  if (!copy.title) fail('请填写标题')
  if (existing) Object.assign(existing, copy)
  else products.unshift(copy)
  return { id: copy.id, status: copy.status, rankTime: copy.rankTime }
}

export function resolveDemoRequest(method, path, query, authorization, body = {}) {
  const auth = /^Bearer xiaoduangong-demo-(\d+)$/.exec(authorization || '')
  const userSchool = auth && findSchool(auth[1])
  const school = userSchool || findSchool(query.guestSchoolId) || schools[0]
  const needsUser = ![
    '/health', '/configs/public', '/schools', '/categories', '/products', '/products/search',
    '/wanted', '/wanted/new-count', '/auth/login'
  ].includes(path) && !/^\/(?:schools|products|wanted)\/\d+$/.test(path)
  if (!userSchool && (needsUser || (method !== 'GET' && path !== '/auth/login'))) {
    fail('请使用演示账号登录', 1002, 401)
  }
  if (method === 'POST' && path === '/upload/image') {
    return { url: '/mk/demo-images/books.webp', thumbUrl: '/mk/demo-images/books.webp' }
  }
  if (method === 'GET') {
    if (path === '/health') return { app: 'xiaoduangong-demo', status: 'UP', demo: true }
    if (path === '/configs/public') return publicConfig
    if (path === '/schools') {
      const kw = (query.kw || '').trim().toLowerCase()
      const matches = schools.filter(s => [s.name, s.shortName, s.city].some(value => value.toLowerCase().includes(kw)))
      return { groups: matches.map(s => ({ letter: s.letter, schools: [s] })), hot: matches.filter(s => s.isHot), total: matches.length }
    }
    if (path.startsWith('/schools/')) {
      const selected = requireData(findSchool(path.split('/').pop()), '未找到学校')
      return { ...selected, onSaleCount: visibleProducts(selected, {}).length }
    }
    if (path === '/categories') {
      return { list: categories.map(c => ({
        ...c, onSaleCount: products.filter(p => p.status === 'ON_SALE' && p.schoolId === school.id && p.categoryId === c.id).length
      })) }
    }
    if (path === '/products' || path === '/products/search') {
      const list = visibleProducts(school, query)
      const result = page(list, query)
      return path === '/products' ? result : { ...result, total: list.length, kw: query.kw || '', suggestWanted: !list.length }
    }
    if (path === '/products/mine') {
      const mine = products.filter(p => p.seller.id === demoUserId)
      const counts = Object.fromEntries(Object.keys(productLabels).map(s => [s, mine.filter(p => p.status === s).length]))
      const list = mine.filter(p => !query.status || p.status === query.status).map(p => ({
        ...p, actions: p.status === 'ON_SALE' ? ['EDIT', 'OFF_SHELF', 'DELETE', 'SHARE'] : ['EDIT', 'ON_SHELF', 'DELETE']
      }))
      return { ...page(list, query), counts }
    }
    if (path === '/favorites') {
      return page(products.filter(p => favorites.has(p.id)).map(p => ({
        ...p, productId: p.id, priceOnFavorite: p.id === '102' ? '28.00' : p.price,
        invalid: p.status !== 'ON_SALE', invalidReason: p.status === 'ON_SALE' ? null : '已下架', favoritedAt: p.createTime
      })), query)
    }
    const product = /^\/products\/(\d+)(\/contact)?$/.exec(path)
    if (product) {
      const p = requireData(products.find(item => item.id === product[1]))
      if (product[2]) return demoContact
      return {
        ...p, publishedAt: p.createTime,
        isFavorite: !!userSchool && favorites.has(p.id), isOwner: !!userSchool && p.seller.id === demoUserId,
        crossSchool: !!userSchool && p.schoolId !== school.id
      }
    }
    if (path === '/wanted' || path === '/wanted/mine') return page(visibleWanted(school, query, path.endsWith('/mine')), query)
    if (path === '/wanted/new-count') return { weekNewCount: visibleWanted(school, {}, false).length }
    if (/^\/wanted\/\d+$/.test(path)) return requireData(wanted.find(w => w.id === path.split('/').pop()))
    if (path === '/user/me') return profile(school)
    if (path === '/user/overview') return {
      onSaleCount: products.filter(p => p.seller.id === demoUserId && p.status === 'ON_SALE').length,
      boughtCount: orders.filter(o => o.role === 'BUY').length, soldCount: orders.filter(o => o.role === 'SELL').length,
      favoriteCount: favorites.size
    }
    if (path === '/messages') return page(notices.filter(n => !query.type || n.type === query.type), query)
    if (path === '/messages/unread-count') return unread()
    if (path === '/subscriptions') return subscriptions
    if (path === '/transfer-auth/status') return { status: 0, enabled: false, authorized: false }
    if (path === '/ai/quota') return { limit: 6, used: 1, remain: 5 }
    if (path === '/orders/confirm-info') {
      const product = requireData(products.find(p => p.id === query.productId))
      return { product, defaultContact: { name: '小弓同学', phone: '' }, deliveryType: product.deliveryType, meetPlace: product.meetPlace, payExpireMinutes: 15, totalAmount: product.price }
    }
    if (path === '/orders') {
      return page(orders.filter(o => (!query.role || o.role === query.role) && (!query.status || o.tradeStatus === query.status))
        .map(o => ({ ...o, productId: o.product.id, title: o.product.title, cover: o.product.cover })), query)
    }
    const order = /^\/orders\/([A-Z0-9]+)(\/(?:pay-status|refunds\/latest))?$/.exec(path)
    if (order) {
      const row = requireData(orders.find(o => o.orderNo === order[1]))
      if (order[2] === '/pay-status') return { paid: !['WAIT_PAY', 'REFUNDING'].includes(row.tradeStatus), tradeStatus: row.tradeStatus }
      if (order[2] === '/refunds/latest') return row.refund
      return row
    }
    if (path === '/settlements') return page(settlements.filter(s => !query.status || s.status === query.status), query)
    if (path === '/settlements/summary') return {
      totalArrived: settlements[0].amount, pendingAmount: settlements[1].amount, waitConfirmCount: 0, needSetupReceive: false
    }
    fail('这个页面场景还没有演示数据', 1004, 404)
  }
  if (path.startsWith('/orders') || path.startsWith('/refunds') || path.startsWith('/settlements') || path.startsWith('/transfer-auth')) {
    fail(readonly)
  }
  if (method === 'POST' && path === '/auth/login') {
    const me = profile(school)
    return { token: tokenPrefix + school.id, user: { ...me, schoolId: school.id, schoolName: school.name }, needSchool: false }
  }
  if (method === 'PUT' && path === '/user/school') {
    const selected = requireData(findSchool(body.schoolId), '未找到学校')
    return { token: tokenPrefix + selected.id, school: selected, hasActiveOrder: false }
  }
  if (method === 'POST' && path === '/user/logout') return {}
  if (method === 'POST' && path === '/ai/publish-suggest') {
    return { title: '闲置好物，支持校内面交', description: '功能正常，有正常使用痕迹。欢迎先看实物再决定。', source: 'RULE' }
  }
  if (method === 'POST' && path === '/products') return saveProduct(body, school)
  const product = /^\/products\/(\d+)(?:\/(favorite|on-shelf|off-shelf|share))?$/.exec(path)
  if (product) {
    const item = requireData(products.find(p => p.id === product[1]))
    const action = product[2]
    if (action === 'favorite' && ['POST', 'DELETE'].includes(method)) {
      if (method === 'POST') favorites.add(item.id)
      else favorites.delete(item.id)
      return { isFavorite: favorites.has(item.id), favoriteCount: item.favoriteCount }
    }
    if (action === 'share' && method === 'POST') return { boosted: false, remainTodayCount: 3 }
    if (item.seller.id !== demoUserId) fail('只能编辑演示账号自己的帖子')
    if (method === 'PUT' && !action) return saveProduct(body, school, item)
    if (method === 'DELETE' && !action) {
      products.splice(products.indexOf(item), 1)
      return {}
    }
    if (method === 'POST' && ['on-shelf', 'off-shelf'].includes(action)) {
      item.status = action === 'on-shelf' ? 'ON_SALE' : 'OFF_SHELF'
      item.statusText = productLabels[item.status]
      item.buyBlockedReason = item.status === 'ON_SALE' ? null : item.statusText
      return { status: item.status, statusText: item.statusText }
    }
  }
  if (method === 'POST' && path === '/wanted') {
    const post = makeWanted({
      id: String(++sequence), title: String(body.title || '').trim(), description: String(body.description || ''),
      categoryId: category(body.categoryId).id, budgetMax: price(body.budgetMax), budgetMin: body.budgetMin ? price(body.budgetMin) : null,
      own: true, schoolId: school.id
    })
    if (!post.title) fail('请填写标题')
    wanted.unshift(post)
    return { id: post.id, expireAt: post.expireAt, status: post.status }
  }
  const demand = /^\/wanted\/(\d+)\/(contact|resolve|close|republish)$/.exec(path)
  if (method === 'POST' && demand) {
    const post = requireData(wanted.find(w => w.id === demand[1]))
    const action = demand[2]
    if (action === 'contact') return demoContact
    if (!post.isMine) fail('只能编辑演示账号自己的需求')
    if (action === 'republish') {
      const copy = makeWanted({ ...post, id: String(++sequence), status: 'ACTIVE', own: true })
      wanted.unshift(copy)
      return { id: copy.id, expireAt: copy.expireAt }
    }
    post.status = action === 'resolve' ? 'RESOLVED' : 'CLOSED'
    post.statusText = wantedLabels[post.status]
    post.remainDays = 0
    post.actions = ['REPUBLISH']
    return { status: post.status, statusText: post.statusText }
  }
  if (method === 'POST' && path === '/messages/read-all') {
    notices.filter(n => !body.type || n.type === body.type).forEach(n => { n.isRead = true })
    return { unreadTotal: unread().total }
  }
  if (method === 'POST' && /^\/messages\/\d+\/read$/.test(path)) {
    const notice = requireData(notices.find(n => n.id === path.split('/')[2]))
    notice.isRead = true
    return { unreadTotal: unread().total }
  }
  if (method === 'PUT' && path === '/subscriptions/settings') {
    subscriptions.settings.enabled = !!body.enabled
    return subscriptions.settings
  }
  if (method === 'POST' && path === '/subscriptions') {
    const id = String(++sequence)
    if (body.type === 'KEYWORD') {
      subscriptions.keywords.push({ id, keyword: String(body.keyword || ''), schoolId: school.id })
    } else {
      const c = category(body.targetId)
      subscriptions.categories.push({ id, targetId: String(c.id), name: c.name })
    }
    return { id }
  }
  if (method === 'DELETE' && /^\/subscriptions\/\d+$/.test(path)) {
    const id = path.split('/').pop()
    subscriptions.keywords = subscriptions.keywords.filter(s => s.id !== id)
    subscriptions.categories = subscriptions.categories.filter(s => s.id !== id)
    return { deleted: true }
  }
  fail('演示模式未开启此项操作')
}
