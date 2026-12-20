// 验证：在 node vm 沙箱里模拟 QuickJS 环境，跑通 bundle 加载 + require + axios(fetch adapter) + cheerio
const fs = require('fs');
const vm = require('vm');

const bundle = fs.readFileSync('./musicfree-runtime.js', 'utf8');

const sandbox = {
  fetch: (url, init) => globalThis.fetch(url, init),
  console: console,
  setTimeout: setTimeout,
  clearTimeout: clearTimeout,
  setInterval: setInterval,
  clearInterval: clearInterval,
  TextEncoder: TextEncoder,
  TextDecoder: TextDecoder,
  URL: URL,
  URLSearchParams: URLSearchParams,
  AbortController: AbortController,
  AbortSignal: AbortSignal,
  btoa: (s) => Buffer.from(s, 'binary').toString('base64'),
  atob: (s) => Buffer.from(s, 'base64').toString('binary'),
  Buffer: Buffer,
  Promise: Promise,
  Math: Math,
  JSON: JSON,
  Object: Object,
  Array: Array,
  String: String,
  Number: Number,
  Boolean: Boolean,
  RegExp: RegExp,
  Date: Date,
  Error: Error,
  TypeError: TypeError,
  encodeURIComponent: encodeURIComponent,
  decodeURIComponent: decodeURIComponent,
  parseInt: parseInt,
  parseFloat: parseFloat,
  isNaN: isNaN,
  Symbol: Symbol,
  Map: Map,
  Set: Set,
  WeakMap: WeakMap,
  WeakSet: WeakSet,
  ArrayBuffer: ArrayBuffer,
  Uint8Array: Uint8Array,
  Int32Array: Int32Array,
  Float64Array: Float64Array,
};
vm.createContext(sandbox);

// 1. 加载 bundle
vm.runInContext(bundle, sandbox);

// 2. 验证各包类型
vm.runInContext(`
  var __m = __musicfree_modules;
  ['axios','cheerio','crypto-js','dayjs','qs','he','big-integer'].forEach(function(k){
    console.log('[verify]', k, '=>', typeof __m[k]);
  });
`, sandbox);

// 3. 设置 axios fetch adapter（复刻 QuickJS 里注入的 fetch 桥接）
vm.runInContext(`
  var axios = __musicfree_modules.axios;
  function __buildQuery(params) {
    if (!params) return '';
    var parts = [];
    for (var k in params) {
      if (params[k] === null || params[k] === undefined) continue;
      parts.push(encodeURIComponent(k) + '=' + encodeURIComponent(String(params[k])));
    }
    return parts.join('&');
  }
  var __nativeFetchAdapter = function(config) {
    var url = config.url;
    var q = __buildQuery(config.params);
    if (q) url += (url.indexOf('?') >= 0 ? '&' : '?') + q;
    var method = (config.method || 'get').toUpperCase();
    var headers = {};
    var h = config.headers || {};
    for (var k in h) { if (h[k] !== undefined) headers[k] = h[k]; }
    var body = config.data;
    var timeout = config.timeout || 20000;
    var controller = new AbortController();
    var timer = setTimeout(function(){ controller.abort(); }, timeout);
    return fetch(url, { method: method, headers: headers, body: body, signal: controller.signal })
      .then(function(res) {
        clearTimeout(timer);
        var outHeaders = {};
        res.headers.forEach(function(v, k) { outHeaders[k.toLowerCase()] = v; });
        return res.text().then(function(text) {
          return { data: text, status: res.status, statusText: res.statusText, headers: outHeaders, config: config, request: {} };
        });
      });
  };
  axios.defaults.adapter = __nativeFetchAdapter;
  axios.defaults.timeout = 20000;
  globalThis.__nativeFetchAdapter = __nativeFetchAdapter;
`, sandbox);

// 4. cheerio 解析
const cheerioOk = vm.runInContext(`
  (function() {
    var cheerio = __musicfree_modules.cheerio;
    var $ = cheerio.load('<ul><li class="a">hello</li><li>world</li></ul>');
    return $('li').first().text();
  })()
`, sandbox);
console.log('[verify] cheerio.parse =>', JSON.stringify(cheerioOk));

// 5. axios 真实 GET（走 fetch adapter）
vm.runInContext(`
  axios.get('https://zh.followlyrics.com/search', { params: { name: 'love', type: 'song' } })
    .then(function(res) {
      console.log('[verify] axios.get status:', res.status, 'dataLen:', String(res.data).length);
    })
    .catch(function(e) {
      console.error('[verify] axios.get FAILED:', e && e.message);
    });
`, sandbox);

// 等 Promise 跑完
setTimeout(() => { console.log('[verify] done'); process.exit(0); }, 20000);
