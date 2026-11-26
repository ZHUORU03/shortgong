import { createServer } from 'node:http'
import { readFile } from 'node:fs/promises'
import { resolveDemoRequest } from './api.mjs'

const port = 18083
const assetRoot = new URL('../../design/xiaoduangong/assets/', import.meta.url)
const allowedImages = new Set(['headphones.webp', 'books.webp', 'lamp.webp', 'guitar.webp', 'bike.webp', 'keyboard.webp'])

function reply(res, status, payload) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' })
  res.end(JSON.stringify(payload))
}

async function parseBody(req) {
  let content = ''
  for await (const chunk of req) {
    content += chunk
    if (content.length > 131_072) throw Object.assign(new Error('演示请求内容过长'), { status: 400, code: 1001 })
  }
  try {
    return content ? JSON.parse(content) : {}
  } catch {
    throw Object.assign(new Error('请求格式不正确'), { status: 400, code: 1001 })
  }
}

async function handle(req, res) {
  const url = new URL(req.url, 'http://127.0.0.1')
  const { pathname } = url
  const method = req.method
  if (method === 'GET' && pathname.startsWith('/mk/demo-images/')) {
    const image = pathname.slice('/mk/demo-images/'.length)
    if (!allowedImages.has(image)) return reply(res, 404, { code: 1004, msg: '演示图片不存在', data: null })
    const bytes = await readFile(new URL(image, assetRoot))
    res.writeHead(200, { 'Content-Type': 'image/webp', 'Cache-Control': 'no-cache' })
    res.end(bytes)
    return
  }
  if (!pathname.startsWith('/mk/api/')) return reply(res, 404, { code: 1004, msg: '仅提供本地小短弓演示接口', data: null })
  const path = pathname.slice('/mk/api'.length)
  const query = Object.fromEntries(url.searchParams)
  const isImageUpload = method === 'POST' && path === '/upload/image'
  if (isImageUpload) req.resume()
  const body = method === 'GET' || isImageUpload ? {} : await parseBody(req)
  return resolveDemoRequest(method, path, query, req.headers.authorization, body)
}

const server = createServer(async (req, res) => {
  try {
    const data = await handle(req, res)
    if (!res.headersSent) reply(res, 200, { code: 0, msg: 'ok', data })
  } catch (err) {
    if (!err.code || typeof err.code !== 'number') console.error(err)
    if (!res.headersSent) {
      reply(res, err.status || 500, { code: Number(err.code) || 1000, msg: err.status ? err.message : '本地演示服务异常', data: null })
    }
  }
})

server.listen(port, '127.0.0.1', () => console.log('小短弓演示 API 已启动，地址 http://127.0.0.1:' + port + '/mk/api'))
