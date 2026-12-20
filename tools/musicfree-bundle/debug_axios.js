// 调试：axios 走 fetch adapter 后 data 是 string 还是 object
const fs = require('fs');
const vm = require('vm');
const { execFileSync } = require('child_process');

const bundle = fs.readFileSync('./musicfree-runtime.js', 'utf8');

function nativeFetchSync(url, method, headersJson, body, timeout) {
  try {
    const headers = JSON.parse(headersJson || '{}');
    const args = ['-sL', '--max-time', String(Math.ceil((timeout || 20000) / 1000)), '-X', method || 'GET'];
    for (const k in headers) args.push('-H', k + ': ' + headers[k]);
    if (body) args.push('--data-binary', body);
    args.push('-w', '|STATUS:%{http_code}|CTYPE:%{content_type}');
    args.push(url);
    const out = execFileSync('curl', args, { encoding: 'utf8', maxBuffer: 20 * 1024 * 1024 });
    const statusM = out.match(/STATUS:(\d+)/);
    const ctypeM = out.match(/CTYPE:([^|]*)/);
    const bodyEnd = out.indexOf('|STATUS:');
    const respBody = bodyEnd >= 0 ? out.slice(0, bodyEnd) : out;
    const respHeaders = {};
    if (ctypeM) respHeaders['content-type'] = ctypeM[1].trim();
    return JSON.stringify({ status: statusM ? parseInt(statusM[1], 10) : 0, headers: respHeaders, body: respBody });
  } catch (e) {
    return JSON.stringify({ error: String((e && e.message) || e) });
  }
}

const sandbox = { console, setTimeout, clearTimeout, TextEncoder, TextDecoder, URL, URLSearchParams, AbortController, AbortSignal, Promise, Math, JSON, Object, Array, String, Number, Boolean, Date, Error, encodeURIComponent, decodeURIComponent, btoa: (s) => Buffer.from(s, 'binary').toString('base64'), atob: (s) => Buffer.from(s, 'base64').toString('binary') };
vm.createContext(sandbox);
vm.runInContext(bundle, sandbox);

const runtimeJs = `
(function() {
  var __global = globalThis;
  var axios = __musicfree_modules['axios'];
  axios.defaults.adapter = function(config) {
    var url = config.url;
    var params = config.params;
    if (params) {
      var parts = [];
      for (var k in params) { if (params[k]===null||params[k]===undefined) continue; parts.push(encodeURIComponent(k)+'='+encodeURIComponent(String(params[k]))); }
      if (parts.length) url += (url.indexOf('?')>=0?'&':'?') + parts.join('&');
    }
    var method = (config.method||'get').toUpperCase();
    var headers = {}; var h = config.headers||{};
    for (var k in h) { if (h[k]!==undefined&&h[k]!==null) headers[k]=String(h[k]); }
    var resJson = __nativeFetchSync(url, method, JSON.stringify(headers), null, 20000);
    var res = JSON.parse(resJson);
    if (res.error) return Promise.reject(new Error(res.error));
    return Promise.resolve({ data: res.body||'', status: res.status||0, statusText:'', headers: res.headers||{}, config: config, request:{} });
  };
  axios.defaults.timeout = 20000;
})();
`;
vm.runInContext(runtimeJs, sandbox);
sandbox.__nativeFetchSync = nativeFetchSync;

(async () => {
  vm.runInContext(`
    var axios = __musicfree_modules['axios'];
    axios.get('https://www.missevan.com/sound/getsearch', {
      params: { s: '广播剧', p: 1, type: 3, page_size: 5 },
      headers: { 'user-agent': 'Mozilla/5.0', accept: 'application/json', referer: 'https://www.missevan.com/sound/search' }
    }).then(function(r) {
      console.log('[debug] typeof data:', typeof r.data);
      console.log('[debug] data prefix:', String(r.data).slice(0, 120));
      console.log('[debug] data.info:', r.data && r.data.info ? 'EXISTS' : 'MISSING');
    }).catch(function(e) { console.log('[debug] error:', e && e.message); });
  `, sandbox);
  await new Promise((r) => setTimeout(r, 100));
})();
