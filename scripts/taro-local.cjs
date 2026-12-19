// 仅用于联合启动和构建。当前 Taro Doctor 读取全局配置时会把 false 回退成 true，
// 直接选择随该版本发布的本地规则，保留原生校验、错误信息和失败退出行为。
const { createRequire } = require('node:module')
const path = require('node:path')
const app = createRequire(path.resolve(__dirname, '../takeout/ease2k-customer-app/package.json'))
const cli = createRequire(app.resolve('@tarojs/cli/bin/taro'))
const doctor = cli('@tarojs/plugin-doctor')
const native = cli('@tarojs/plugin-doctor/js-binding')

doctor.validateConfig = async config => {
  // 与 Doctor 的配置序列化保持一致，函数必须保留为专用标记。
  const json = JSON.stringify(config, (_, value) =>
    typeof value === 'function' ? '__function__' : value)
  return native.validateConfig(json, '', false)
}

if (require.main === module) {
  app('@tarojs/cli/bin/taro')
}
module.exports = doctor.validateConfig
