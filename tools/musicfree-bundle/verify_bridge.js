// T15 桥接逻辑验证：同步返回 / 异步返回 / 抛错 / reject 四种形态
const vm = require('vm');

const sandbox = { console, setTimeout, clearTimeout, Promise, JSON, Object, Array, String, Number, Error, TypeError };
vm.createContext(sandbox);

const runtimeJs = `
(function() {
  var __global = globalThis;
  __global.__plugins = {};
  __global.__loadPlugin = function(id, script) {
    var module = { exports: {} }; var exports = module.exports;
    var fn = new Function('module','exports','require', script);
    fn(module, exports, function(name){ throw new Error('no require in test'); });
    __global.__plugins[id] = module.exports;
    var info = module.exports || {};
    return JSON.stringify({
      platform: info.platform||'', version: info.version||'',
      hasSearch: (typeof info.search==='function'),
      hasGetMediaSource: (typeof info.getMediaSource==='function'),
      hasGetLyric: (typeof info.getLyric==='function')
    });
  };
  __global.__callPlugin = function(id, method, argsJson) {
    var plugin = __global.__plugins[id];
    __global.__error = null; __global.__result = null;
    if (!plugin) { __global.__error = '插件未加载: ' + id; return; }
    var fn = plugin[method];
    if (typeof fn !== 'function') { __global.__error = '插件未实现 ' + method + '（typeof=' + typeof fn + '）'; return; }
    var args = argsJson ? JSON.parse(argsJson) : [];
    var p;
    try { p = fn.apply(plugin, args); }
    catch (e) { __global.__error = '同步调用抛异常: ' + (e && e.stack ? e.stack : (e && e.message ? e.message : String(e))); return; }
    function setResult(r) {
      try { __global.__result = (r === undefined || r === null) ? 'null' : JSON.stringify(r); }
      catch (e2) { __global.__error = '结果序列化失败: ' + (e2 && e2.message ? e2.message : String(e2)); }
    }
    function setError(e) { __global.__error = (e && e.stack) ? String(e.stack) : (e && e.message ? String(e.message) : String(e)); }
    if (p && typeof p.then === 'function') { p.then(setResult, setError); }
    else { setResult(p); }
  };
})();
`;
vm.runInContext(runtimeJs, sandbox);

// 测试插件：四种 getMediaSource 形态
const testPlugin = `
module.exports = {
  platform: 'test',
  version: '1.0',
  getMediaSourceSync: function() { return { url: 'https://example.com/sync.mp3' }; },
  async getMediaSourceAsync() { return { url: 'https://example.com/async.mp3', headers: { referer: 'x' } }; },
  async getMediaSourceThrow() { throw new Error('boom-in-async'); },
  async getMediaSourceReject() { return Promise.reject(new Error('rejected-in-async')); },
  getMediaSourceSyncThrow() { throw new Error('boom-sync'); },
};
`;
vm.runInContext(`__loadPlugin('t', ${JSON.stringify(testPlugin)})`, sandbox);
console.log('[loadPlugin] info:', vm.runInContext(`__loadPlugin('t', ${JSON.stringify(testPlugin)})`, sandbox));

async function call(method, args) {
  vm.runInContext(`__callPlugin('t', '${method}', ${JSON.stringify(JSON.stringify(args))})`, sandbox);
  await new Promise((r) => setTimeout(r, 30));
  const result = vm.runInContext('globalThis.__result', sandbox);
  const error = vm.runInContext('globalThis.__error', sandbox);
  return { result, error };
}

(async () => {
  let r;

  r = await call('getMediaSourceSync', [{ id: '1' }, 'standard']);
  console.log('[sync 返回]      result=', r.result, ' error=', r.error);

  r = await call('getMediaSourceAsync', [{ id: '1' }, 'standard']);
  console.log('[async 返回]      result=', r.result, ' error=', r.error);

  r = await call('getMediaSourceThrow', [{ id: '1' }, 'standard']);
  console.log('[async 抛错]      result=', r.result, ' error=', r.error);

  r = await call('getMediaSourceReject', [{ id: '1' }, 'standard']);
  console.log('[async reject]    result=', r.result, ' error=', r.error);

  r = await call('getMediaSourceSyncThrow', [{ id: '1' }, 'standard']);
  console.log('[同步抛错]        result=', r.result, ' error=', r.error);

  r = await call('noSuchMethod', [{ id: '1' }]);
  console.log('[方法缺失]        result=', r.result, ' error=', r.error);
})();
