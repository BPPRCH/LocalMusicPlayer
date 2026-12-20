// MusicFree 运行时内置 npm 包清单（对齐官方 require 沙箱，webdav 暂缓）。
// esbuild --bundle --format=iife --global-name=__musicfree_modules 打包后，
// 产物暴露 var __musicfree_modules = { axios, cheerio, ... }，供 QuickJS 运行时 require 按名取包。
module.exports = {
  axios: require('axios'),
  cheerio: require('cheerio'),
  'crypto-js': require('crypto-js'),
  dayjs: require('dayjs'),
  qs: require('qs'),
  he: require('he'),
  'big-integer': require('big-integer'),
};
