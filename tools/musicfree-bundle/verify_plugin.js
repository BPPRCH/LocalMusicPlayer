// 用 node 模拟 QuickJS 环境，完整跑通：加载 bundle + 注入 RUNTIME_JS + 加载 audiomack 插件 + search
const fs = require('fs');
const vm = require('vm');
const { execFileSync } = require('child_process');

const bundle = fs.readFileSync('./musicfree-runtime.js', 'utf8');
const plugin = fs.readFileSync('./mf_maoerfm.js', 'utf8');

// 同步 fetch 模拟（QuickJS 里是 Java 同步阻塞；node 里用 curl 同步实现）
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
    const out = execFileSync('curl', args, { encoding: 'utf8', maxBuffer: 20 * 1024 * 1024 });
    const statusM = out.match(/STATUS:(\d+)/);
    const ctypeM = out.match(/CTYPE:([^|]*)/);
    const bodyEnd = out.indexOf('|STATUS:');
    const respBody = bodyEnd >= 0 ? out.slice(0, bodyEnd) : out;
    const status = statusM ? parseInt(statusM[1], 10) : 0;
    const ctype = ctypeM ? ctypeM[1].trim() : '';
    const respHeaders = {};
    if (ctype) respHeaders['content-type'] = ctype;
    return JSON.stringify({ status, headers: respHeaders, body: respBody });
  } catch (e) {
    return JSON.stringify({ error: String((e && e.message) || e) + ' | stderr: ' + String((e && e.stderr) || '') });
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

// 注入 RUNTIME_JS（与 MusicFreeRuntime.kt 的 RUNTIME_JS 等价，__nativeFetchSync 用上面的模拟）
const runtimeJs = `
(function() {
  var __global = globalThis;
  var __require = function(name) {
    var m = __musicfree_modules[name];
    if (m === undefined) throw new Error('Module not found: ' + name);
    return m;
  };
  __global.__require = __require;
  __global.env = { getUserVariables: function(){return {};}, os:'android', appVersion:'0.1.0', lang:'zh-CN' };
  if (typeof process === 'undefined') __global.process = { env:{}, platform:'android', versions:{} };
  if (typeof btoa === 'undefined') { __global.btoa = function(s){return __nativeBtoa(String(s));}; __global.atob = function(s){return __nativeAtob(String(s));}; }
  if (typeof setTimeout === 'undefined') {
    __global.setTimeout = function(fn){ if(typeof fn==='function') fn(); return 0; };
    __global.clearTimeout = function(){};
    __global.setInterval = function(){ return 0; };
    __global.clearInterval = function(){};
  }
  __global.fetch = function(url, init) {
    init = init || {};
    var method = (init.method || 'GET').toUpperCase();
    var headers = init.headers || {};
    var body = (init.body === undefined || init.body === null) ? null : String(init.body);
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
      var body = null;
      if (config.data!==undefined&&config.data!==null) body = (typeof config.data==='string')?config.data:JSON.stringify(config.data);
      var resJson = __nativeFetchSync(url, method, JSON.stringify(headers), body, 20000);
      var res = JSON.parse(resJson);
      if (res.error) return Promise.reject(new Error(res.error));
      return Promise.resolve({ data: res.body||'', status: res.status||0, statusText:'', headers: res.headers||{}, config: config, request:{} });
    };
    axios.defaults.timeout = 20000;
  }
  __global.__plugins = {};
  __global.__loadPlugin = function(id, script) {
    var module = { exports: {} };
    var exports = module.exports;
    var fn = new Function('module','exports','require', script);
    fn(module, exports, __require);
    __global.__plugins[id] = module.exports;
    var info = module.exports || {};
    return JSON.stringify({ platform: info.platform||'', version: info.version||'' });
  };
  __global.__callPlugin = function(id, method, argsJson) {
    var plugin = __global.__plugins[id];
    __global.__error = undefined; __global.__result = undefined;
    if (!plugin) { __global.__error = '插件未加载: '+id; return; }
    var fn = plugin[method];
    if (typeof fn !== 'function') { __global.__error = '插件未实现 '+method; return; }
    var args = argsJson ? JSON.parse(argsJson) : [];
    Promise.resolve(fn.apply(plugin, args)).then(function(r) {
      __global.__result = (r===undefined||r===null)?'null':JSON.stringify(r);
    }).catch(function(e){ __global.__error = String(e&&e.message?e.message:e); });
  };
})();
`;
vm.runInContext(runtimeJs, sandbox);

// 注入同步 fetch 模拟（直接挂到沙箱，闭包保留 execFileSync）
sandbox.__nativeFetchSync = nativeFetchSync;
sandbox.__nativeBtoa = (s) => Buffer.from(s, 'binary').toString('base64');
sandbox.__nativeAtob = (s) => Buffer.from(s, 'base64').toString('binary');

(async () => {
  const info = vm.runInContext(`__loadPlugin('test', ${JSON.stringify(plugin)})`, sandbox);
  console.log('[plugin] info:', info);

  vm.runInContext(`__callPlugin('test', 'search', ${JSON.stringify(JSON.stringify(['广播剧', 1, 'music']))})`, sandbox);
  await new Promise((r) => setTimeout(r, 100));
  const result = vm.runInContext('globalThis.__result', sandbox);
  const error = vm.runInContext('globalThis.__error', sandbox);
  console.log('[search] error:', error);
  if (result) {
    const r = JSON.parse(result);
    const data = r.data || [];
    console.log('[search] isEnd:', r.isEnd, 'count:', data.length);
    if (data[0]) {
      console.log('[search] first item keys:', Object.keys(data[0]).join(','));
      console.log('[search] first item:', JSON.stringify(data[0]).slice(0, 300));
      vm.runInContext(`__callPlugin('test', 'getMediaSource', ${JSON.stringify(JSON.stringify([data[0], 'standard']))})`, sandbox);
      await new Promise((r) => setTimeout(r, 100));
      const msResult = vm.runInContext('globalThis.__result', sandbox);
      const msError = vm.runInContext('globalThis.__error', sandbox);
      console.log('[getMediaSource] error:', msError);
      if (msResult) console.log('[getMediaSource] result:', msResult.slice(0, 300));
    }
  }
})();
