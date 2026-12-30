// 仅在用户主动定位时读取浏览器坐标，店铺编辑与附近搜索共用。
export function locate(): Promise<GeolocationCoordinates> {
  return new Promise((resolve, reject) => {
    if (!navigator.geolocation) {
      reject(new Error("当前环境不支持定位"));
      return;
    }
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => resolve(coords),
      (error) =>
        reject(new Error(error.code === 1 ? "定位权限未开启" : "定位失败")),
      { timeout: 10000 },
    );
  });
}
