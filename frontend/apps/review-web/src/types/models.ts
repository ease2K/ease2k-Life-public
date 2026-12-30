export type Shop = {
  id: number;
  name: string;
  images: string;
  city?: string;
  area?: string;
  address?: string;
  openHours?: string;
  avgPrice?: number;
  score?: number;
  typeId: number;
  // 仅详情返回当前已开通服务，旧版接口缺少字段时不展示入口。
  services?: { type: string; enabled: boolean }[];
  // 仅附近查询返回直线距离，单位米。
  distance?: number;
  sold?: number;
  // 仅首页推荐携带理由，普通检索与详情不展示。
  reason?: string;
};
export type Post = {
  hidden?: number;
  id: number;
  shopId: number;
  userId: number;
  name?: string;
  icon?: string;
  images: string;
  title: string;
  content: string;
  liked: number;
  // 当前登录用户的点赞状态，游客始终为 false。
  isLike: boolean;
};
export type Voucher = {
  validDays: number;
  tradable: boolean;
  id: number;
  type: number;
  title: string;
  subTitle?: string;
  rules?: string;
  payValue: number;
  actualValue: number;
  // 已购标记只对应当前登录账号。
  purchased?: boolean;
  stock?: number;
  beginTime?: string;
  endTime?: string;
};
