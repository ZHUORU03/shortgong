const minute = 60_000

function time(minutesAgo) {
  return new Date(Date.now() - minutesAgo * minute).toISOString()
}

const image = name => '/mk/demo-images/' + name + '.webp'

export const schools = [
  { id: 1, name: '北京大学', shortName: '北大', city: '北京', letter: 'B', isHot: true },
  { id: 2, name: '清华大学', shortName: '清华', city: '北京', letter: 'Q', isHot: true },
  { id: 3, name: '复旦大学', shortName: '复旦', city: '上海', letter: 'F', isHot: true },
  { id: 4, name: '萍乡学院', shortName: '萍院', city: '萍乡', letter: 'P', isHot: false }
]

export const categories = [
  { id: 1, name: '数码', icon: 'device' },
  { id: 2, name: '教材书籍', icon: 'book' },
  { id: 3, name: '生活用品', icon: 'home' },
  { id: 4, name: '运动出行', icon: 'sports' },
  { id: 5, name: '乐器', icon: 'music' },
  { id: 6, name: '视频剪辑', icon: 'video' },
  { id: 7, name: 'PPT 排版', icon: 'layout' }
]

export const demoUserId = '900'
export const demoContact = { phone: null, wechat: '仅演示·微信号', qq: null, remainTodayCount: 9 }
export const productLabels = { ON_SALE: '已上架', OFF_SHELF: '已下架', TRADING: '交易中', SOLD: '已售出', VIOLATED: '违规下架' }
export const wantedLabels = { ACTIVE: '进行中', RESOLVED: '已解决', CLOSED: '已关闭', EXPIRED: '已过期' }
export const orderLabels = {
  WAIT_PAY: '待支付', WAIT_DELIVER: '待交付', WAIT_CONFIRM: '待确认收货', FINISHED: '已完成', REFUNDING: '退款中'
}

export function profile(school) {
  return {
    id: demoUserId, nickname: '小弓同学', avatar: '', phoneTail: '0000',
    hasPhone: true, school, createdAt: time(30_000), soldCount: 3
  }
}

export function makeProduct({ id, title, description, categoryId, price, cover, nickname, age = 0, schoolId = 1, own = false, status = 'ON_SALE' }) {
  const school = schools.find(s => s.id === schoolId)
  const seller = own ? profile(school) : { id: '901', nickname, avatar: '', soldCount: 2 }
  return {
    id, title, description, categoryId, price, origPrice: null, cover,
    categoryName: categories.find(c => c.id === categoryId)?.name || '',
    condLevel: 'LIKE_NEW', condText: '九成新', createTime: time(age), rankTime: time(age),
    schoolId, school, seller: { ...seller, schoolName: school.name, joinedAt: time(50_000) },
    images: [{ url: cover, thumbUrl: cover }],
    deliveryType: 'MEET', deliveryText: '校内面交', meetPlace: '图书馆一层公共区',
    status, statusText: productLabels[status], viewCount: 42, favoriteCount: 4,
    buyBlockedReason: status === 'ON_SALE' ? null : productLabels[status]
  }
}

const sampleProducts = [
  { id: '101', title: '索尼头戴式降噪耳机', description: '自习时用的耳机，蓝牙和降噪正常，附收纳包。可以在图书馆一楼试听。', categoryId: 1, price: '180.00', cover: image('headphones'), nickname: '阿禾', age: 12 },
  { id: '102', title: '高数教材和习题集', description: '用完的一套高数课本，教材有少量笔记，习题集基本空白。', categoryId: 2, price: '22.00', cover: image('books'), nickname: '路遥', age: 37 },
  { id: '103', title: '宿舍可调光台灯', description: '三档亮度，灯臂可以折叠。换了桌面灯后闲置。', categoryId: 3, price: '35.00', cover: image('lamp'), own: true, age: 87 },
  { id: '104', title: '民谣木吉他，附琴包', description: '社团活动用过几个学期，弦刚换，欢迎到琴房试弹。', categoryId: 5, price: '220.00', cover: image('guitar'), nickname: '小满', age: 160 },
  { id: '105', title: '校园代步折叠单车', description: '刹车和折叠扣都正常，座管有日常使用痕迹。', categoryId: 4, price: '260.00', cover: image('bike'), nickname: '松果', age: 360 },
  { id: '106', title: '奶白机械键盘，适合宿舍学习', description: '有线款，轴体声音偏轻。附连接线，键帽已清洁。', categoryId: 1, price: '99.00', cover: image('keyboard'), own: true, status: 'OFF_SHELF', age: 720 },
  { id: '107', title: '成套专业课参考书', description: '图书馆门口可当面取，按套转让。书页有几处铅笔标注。', categoryId: 2, price: '45.00', cover: image('books'), nickname: '小清', schoolId: 2, age: 84 },
  { id: '108', title: '轻便耳机，适合通勤', description: '接线完好，耳罩清洁，可当面确认。', categoryId: 1, price: '59.00', cover: image('headphones'), nickname: '林同学', schoolId: 3, age: 278 }
]

export function makeWanted({ id, title, description, categoryId, budgetMax, budgetMin = null, age = 0, schoolId = 1, own = false, status = 'ACTIVE' }) {
  return {
    id, title, description, categoryId, budgetMax, budgetMin, schoolId, status,
    categoryName: categories.find(c => c.id === categoryId)?.name || '',
    condLevel: null, condText: '', deliveryType: 'MEET', remainDays: status === 'ACTIVE' ? 13 : 0,
    publishAt: time(age), expireAt: time(-13 * 1440), viewCount: 15, contactCount: 2,
    isMine: own, canContact: !own && status === 'ACTIVE',
    publisher: { id: own ? demoUserId : '902', nickname: own ? '小弓同学' : '纸飞机', avatar: '' },
    statusText: wantedLabels[status],
    actions: own && status === 'ACTIVE' ? ['RESOLVE', 'CLOSE'] : []
  }
}

const sampleWanted = [
  { id: '201', title: '找同学剪一条社团招新视频', description: '素材已拍好，想剪 45 秒的竖屏短视频。周五前出初版，可以当面沟通风格和字幕。', categoryId: 6, budgetMax: '80.00', age: 36 },
  { id: '202', title: '帮忙排一套社团路演 PPT', description: '有 10 页大纲，需要统一标题、图表和配色。可在食堂附近碰面，先一起看提纲。', categoryId: 7, budgetMin: '40.00', budgetMax: '60.00', age: 120 },
  { id: '203', title: '想收一套高数教材', description: '同版本就行，有少量笔记也可以。下周上课前需要。', categoryId: 2, budgetMax: '30.00', own: true, age: 180 },
  { id: '204', title: '找一盏宿舍台灯', description: '暖光、能调节角度，晚饭后可以自取。', categoryId: 3, budgetMin: '20.00', budgetMax: '40.00', age: 480 },
  { id: '205', title: '想收自习用的键盘', description: '希望轴体轻一点，有线无线都可以。', categoryId: 1, budgetMax: '85.00', own: true, status: 'RESOLVED', age: 2200 },
  { id: '206', title: '找人帮忙整理社团例会短片', description: '两段现成素材，只需剪辑和上字幕，周末确认成片。', categoryId: 6, budgetMax: '70.00', schoolId: 2, age: 140 }
]

export function newFixtures() {
  return {
    products: sampleProducts.map(makeProduct),
    wanted: sampleWanted.map(makeWanted),
    favorites: new Set(['101', '102', '106']),
    notices: [
      { id: '301', type: 'SYSTEM', title: '欢迎来到小短弓', content: '把用不上的闲置留给同学，也可以发帖找人帮忙。', isRead: false, createdAt: time(10) },
      { id: '302', type: 'ALERT', title: '收藏的高数教材更新了价格', content: '可以点开看看新版闲置详情。', isRead: false, createdAt: time(64), targetPath: '/pages/product-detail/index?id=102' },
      { id: '303', type: 'TRADE', title: '一笔历史订单等待确认', content: '这是一条演示通知，用来预览订单页。', isRead: true, createdAt: time(180), targetPath: '/pages/order-detail/index?orderNo=XD2026001' }
    ],
    subscriptions: {
      settings: { enabled: true, quietStart: '22:00', quietEnd: '08:00', dailyLimit: 3 },
      keywords: [{ id: '501', keyword: '高数', schoolId: 1 }],
      categories: [{ id: '502', targetId: '6', name: '视频剪辑' }],
      limits: { keywordMax: 10, categoryMax: 10 }
    }
  }
}

export function demoOrders(products) {
  return [
    ['XD2026001', 'BUY', 'WAIT_CONFIRM', '102', 'CONFIRM', '确认收货'],
    ['XD2026002', 'SELL', 'WAIT_DELIVER', '103', 'UPLOAD_PROOF', '上传凭证'],
    ['XD2026003', 'SELL', 'FINISHED', '106', '', ''],
    ['XD2026004', 'BUY', 'WAIT_PAY', '101', 'PAY', '继续支付'],
    ['XD2026005', 'BUY', 'REFUNDING', '104', '', '']
  ].map(([orderNo, role, tradeStatus, productId, action, actionText], index) => {
    const product = products.find(p => p.id === productId)
    const waitingForConfirm = tradeStatus === 'WAIT_CONFIRM'
    const totalAmount = product.price
    const fee = Math.max(Number(totalAmount) * 0.02, 0.5)
    const createdAt = time(180 * (index + 1))
    return {
      orderNo, role, tradeStatus, statusText: orderLabels[tradeStatus], product, totalAmount, createdAt,
      deliveryType: 'MEET', meetPlace: '图书馆一层公共区', remark: '演示订单',
      amounts: {
        totalAmount, feeVisible: role === 'SELL', platformFee: role === 'SELL' ? fee.toFixed(2) : null,
        settleAmount: role === 'SELL' ? (totalAmount - fee).toFixed(2) : null
      },
      counterparty: { nickname: '同学 · 演示', avatar: '' },
      contact: { name: '同学 · 演示', phone: null, phoneTail: null },
      proof: waitingForConfirm ? { images: [product.cover], deliverAt: time(42) } : { images: [], deliverAt: null },
      timeline: [{ status: 'WAIT_PAY', text: '订单已创建', time: createdAt }, { status: tradeStatus, text: orderLabels[tradeStatus], time: time(44) }],
      countdown: waitingForConfirm ? { field: 'autoConfirm', remainSec: 47 * 3600, deadline: time(-47 * 60) }
        : tradeStatus === 'WAIT_PAY' ? { field: 'payExpire', remainSec: 360, deadline: time(-6) } : null,
      actions: action ? [action, ...(waitingForConfirm ? ['APPLY_REFUND'] : [])] : [],
      primaryAction: action ? { action, text: actionText } : null,
      refund: tradeStatus === 'REFUNDING' ? { refundNo: 'XDR001', status: 'PENDING', statusText: '待处理', amount: totalAmount, createdAt } : null,
      settlement: role === 'SELL' && tradeStatus === 'FINISHED' ? { status: 'ARRIVED', amount: (totalAmount - fee).toFixed(2), arriveAt: time(95) } : null
    }
  })
}

export function demoSettlements(orders) {
  const example = orders.find(o => o.orderNo === 'XD2026003')
  return [
    { billNo: 'XDS2026001', orderNo: example.orderNo, productTitle: example.product.title, totalAmount: example.totalAmount, platformFee: example.amounts.platformFee, amount: example.amounts.settleAmount, status: 'ARRIVED', statusText: '已到账', createdAt: time(95) },
    { billNo: 'XDS2026002', orderNo: 'XD2026002', productTitle: '宿舍可调光台灯', totalAmount: '35.00', platformFee: '0.70', amount: '34.30', status: 'RETRYING', statusText: '转账重试中', createdAt: time(310) }
  ]
}
