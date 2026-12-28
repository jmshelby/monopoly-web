// Serves the built site the way the host does, going by firebase.json:
// the page for every address that isn't a file, and the host's headers.
const fs = require('fs')
const http = require('http')
const path = require('path')
const {hosting} = require('../firebase.json')

const root = path.join(__dirname, '..', hosting.public)
const everywhere = (hosting.headers || []).filter(h => h.source === '**').flatMap(h => h.headers)

const types = {
  '.css': 'text/css',
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.txt': 'text/plain; charset=utf-8',
  '.woff2': 'font/woff2'
}

const isFile = file => fs.statSync(file, {throwIfNoEntry: false})?.isFile()

http.createServer((request, response) => {
  const {pathname} = new URL(request.url, 'http://localhost')
  const wanted = path.join(root, path.normalize(decodeURIComponent(pathname)))
  const file = isFile(wanted) ? wanted : path.join(root, 'index.html')
  for (const {key, value} of everywhere) response.setHeader(key, value)
  response.setHeader('Content-Type', types[path.extname(file)] || 'application/octet-stream')
  fs.createReadStream(file).pipe(response)
}).listen(process.argv[2])
