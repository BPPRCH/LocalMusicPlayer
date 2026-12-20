// T18 多源 + quality 降级链验证：猫耳FM(super→空, standard→url) + bilibili(super→高码率)
const fs = require('fs');
const vm = require('vm');
const { execFileSync } = require('child_process');

const bundle = fs.readFileSync('./musicfree-runtime.js', 'utf8');
const maoerfm = fs.readFileSync('./mf_maoerfm.js', 'utf8');
const bilibili = fs.readFileSync('./mf_bilibili.js', 'utf8');

function nativeFetchSync(url, method, headersJson, body, timeout) {
  try {
    const headers = JSON.parse(headersJson || '{}');
    const args = ['-sL', '--compressed', '--max-time', String(Math.ceil((timeout || 20000) / 1000)), '-X', method || 'GET'];
    for (const k in headers) {
      const lk = k.toLowerCase();
      if (lk === 'accept-encoding' || lk === 'content-length') continue;
      args.push('-H', k + ': ' + headers[k]);
    }
    if (body) args.push('--data-binary', body);
    args.push('-w', '|STATUS:%{http_code}|CTYPE:%{content_type}');
    args.push(url);
    const out = execFileSync('curl', args, { encoding: 'utf8', maxBuffer: 30 * 1024 * 1024 });
    const statusM = out.match(/STATUS:(\d+)/);
    const ctypeM = out.match(/CTYPE:([^|]*)/);
    const bodyEnd = out.indexOf('|STATUS:');
    const respBody = bodyEnd >= 0 ? out.slice(0, bodyEnd) : out;
    const status = statusM ? parseInt(statusM[1], 10) : 0;
    const ctype = ctypeM ? ctypeM[1].trim() : '';
    return JSON.stringify({ status, headers: ctype ? { 'content-type': ctype } : {}, body: respBody });
  } catch (e) {
    return JSON.stringify({ error: String((e && e.message) || e) });
  }
}

const sandbox = {
  console, setTimeout, clearTimeout, setInterval, clearInterval,
  TextEncoder, TextDecoder, URL, URLSearchParams, AbortController, AbortSignal,
  btoa: (s) => Buffer.from(s, 'binary').toString('base64'),
  atob: (s) => Buffer.from(s, 'base64').toString('binary'),
  Buffer, Promise, Math, JSON, Object, Array, String, Number, Boolean, RegExp, Date,
  Error, TypeError, encodeURIComponent, decodeURIComponent, parseInt, parseFloat, isNaN,
  Symbol, Map, Set, WeakMap, WeakSet, ArrayBuffer, Uint8Array, Int32Array, Float64Array,
};
vm.createContext(sandbox);
vm.runInContext(bundle, sandbox);

const runtimeJs = `
(function() {
  var __global = globalThis;
  var __require = function(name) { var m = __musicfree_modules[name]; if (m===undefined) throw new Error('Module not found: '+name); return m; };
  __global.__require = __require;
  __global.env = { getUserVariables: function(){return {};}, os:'android', appVersion:'0.1.0', lang:'zh-CN' };
  if (typeof process === 'undefined') __global.process = { env:{}, platform:'android', versions:{} };
  if (typeof setTimeout === 'undefined') { __global.setTimeout = function(fn){ if(typeof fn==='function') fn(); return 0; }; __global.clearTimeout=function(){}; }
  __global.fetch = function(url, init) {
    init = init || {};
    var method = (init.method || 'GET').toUpperCase();
    var headers = init.headers || {};
    var body = (init.body===undefined||init.body===null) ? null : String(init.body);
    var resJson = __nativeFetchSync(String(url), method, JSON.stringify(headers), body, 20000);
    var res = JSON.parse(resJson);
    if (res.error) return Promise.reject(new Error(res.error));
    var resp = { status: res.status||0, statusText:'', ok:(res.status>=200&&res.status<300), headers:res.headers||{}, url:String(url), _body:res.body||'' };
    resp.text = function(){ return Promise.resolve(this._body); };
    resp.json = function(){ return Promise.resolve(JSON.parse(this._body)); };
    resp.arrayBuffer = function(){ return Promise.resolve(this._body); };
    return Promise.resolve(resp);
  };
  var axios = __musicfree_modules['axios'];
  if (axios && axios.defaults) {
    axios.defaults.adapter = function(config) {
      var url = config.url; var params = config.params;
      if (params) { var parts=[]; for (var k in params){ if(params[k]===null||params[k]===undefined) continue; parts.push(encodeURIComponent(k)+'='+encodeURIComponent(String(params[k]))); } if(parts.length) url += (url.indexOf('?')>=0?'&':'?')+parts.join('&'); }
      var method = (config.method||'get').toUpperCase();
      var headers = {}; var h = config.headers||{}; for (var k in h){ if(h[k]!==undefined&&h[k]!==null) headers[k]=String(h[k]); }
      var body = null; if (config.data!==undefined&&config.data!==null) body = (typeof config.data==='string')?config.data:JSON.stringify(config.data);
      var resJson = __nativeFetchSync(url, method, JSON.stringify(headers), body, 20000);
      var res = JSON.parse(resJson);
      if (res.error) return Promise.reject(new Error(res.error));
      return Promise.resolve({ data: res.body||'', status: res.status||0, statusText:'', headers: res.headers||{}, config: config, request:{} });
    };
    axios.defaults.timeout = 20000;
  }
  __global.__plugins = {};
  __global.__loadPlugin = function(id, script) {
    var module = { exports: {} }; var exports = module.exports;
    var fn = new Function('module','exports','require', script);
    fn(module, exports, __require);
    __global.__plugins[id] = module.exports;
    return JSON.stringify({ platform: (module.exports&&module.exports.platform)||'' });
  };
  __global.__callPlugin = function(id, method, argsJson) {
    var plugin = __global.__plugins[id];
    __global.__error = null; __global.__result = null;
    if (!plugin) { __global.__error = '插件未加载'; return; }
    var fn = plugin[method];
    if (typeof fn !== 'function') { __global.__error = '未实现 '+method; return; }
    var args = argsJson ? JSON.parse(argsJson) : [];
    function fmtError(e){ var m=(e&&e.message)?String(e.message):String(e); var s=(e&&e.stack)?String(e.stack):''; return m + (s?String.fromCharCode(10)+s:''); }
    var p;
    try { p = fn.apply(plugin, args); }
    catch(e){ __global.__error = fmtError(e); return; }
    function setResult(r){ try { __global.__result = (r===undefined||r===null)?'null':JSON.stringify(r); } catch(e2){ __global.__error='序列化失败:'+String(e2&&e2.message||e2); } }
    function setError(e){ __global.__error = fmtError(e); }
    if (p && typeof p.then === 'function') p.then(setResult, setError); else setResult(p);
  };
})();
`;
vm.runInContext(runtimeJs, sandbox);
sandbox.__nativeFetchSync = nativeFetchSync;
sandbox.__nativeBtoa = (s) => Buffer.from(s, 'binary').toString('base64');
sandbox.__nativeAtob = (s) => Buffer.from(s, 'base64').toString('binary');

const call = (id, method, args) => {
  vm.runInContext(`__callPlugin(${JSON.stringify(id)}, ${JSON.stringify(method)}, ${JSON.stringify(JSON.stringify(args))})`, sandbox);
  return new Promise((resolve) => setTimeout(() => {
    resolve({
      result: vm.runInContext('globalThis.__result', sandbox),
      error: vm.runInContext('globalThis.__error', sandbox),
    });
  }, 200));
};

(async () => {
  // ===== 猫耳FM =====
  console.log('===== 猫耳FM =====');
  vm.runInContext(`__loadPlugin('mao', ${JSON.stringify(maoerfm)})`, sandbox);
  const maoSearch = await call('mao', 'search', ['广播剧', 1, 'music']);
  console.log('[猫耳FM search] error:', maoSearch.error);
  let maoItem = null;
  if (maoSearch.result) {
    const r = JSON.parse(maoSearch.result);
    console.log('[猫耳FM search] count:', (r.data || []).length);
    maoItem = (r.data || [])[0];
    if (maoItem) console.log('[猫耳FM first] title:', maoItem.title, 'id:', maoItem.id);
  }
  if (maoItem) {
    const superR = await call('mao', 'getMediaSource', [maoItem, 'super']);
    console.log('[猫耳FM getMediaSource super] result:', superR.result, 'error:', superR.error);
    const stdR = await call('mao', 'getMediaSource', [maoItem, 'standard']);
    console.log('[猫耳FM getMediaSource standard] result:', (stdR.result || '').slice(0, 200), 'error:', stdR.error);
  }

  console.log('');
  console.log('===== bilibili =====');
  vm.runInContext(`__loadPlugin('bili', ${JSON.stringify(bilibili)})`, sandbox);
  const biliSearch = await call('bili', 'search', ['晴天', 1, 'music']);
  console.log('[bilibili search] error:', biliSearch.error);
  let biliItem = null;
  if (biliSearch.result) {
    const r = JSON.parse(biliSearch.result);
    console.log('[bilibili search] count:', (r.data || []).length);
    biliItem = (r.data || [])[0];
    if (biliItem) console.log('[bilibili first] title:', biliItem.title, 'bvid:', biliItem.bvid);
  }
  if (biliItem) {
    const superR = await call('bili', 'getMediaSource', [biliItem, 'super']);
    console.log('[bilibili getMediaSource super] error:', superR.error);
    if (superR.result) {
      const ms = JSON.parse(superR.result);
      console.log('[bilibili super] url 含音频轨:', (ms.url || '').match(/-(\d+)\.m4s/)?.[0] || '非m4s');
      console.log('[bilibili super] url:', (ms.url || '').slice(0, 120));
    } else {
      console.log('[bilibili super] result 为空');
    }
  }
})();
