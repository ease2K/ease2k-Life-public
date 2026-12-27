import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { ChevronRight } from "lucide-react";
import {
  request,
  type Shop,
  useFeed,
  useSession,
  useCity,
  useShops,
  usePosts,
} from "../../api";
import { Status, ShopCard, Posts, More } from "../../components/common/ui";
import { Categories, useNearby } from "../../components/shop/ShopDiscovery";

export function Home() {
  // 未选城市时展示全站推荐。
  const { city } = useCity();
  const signed = useSession((state) => state.signed);
  const [params, setParams] = useSearchParams();
  const following = signed && params.get("tab") === "following";
  const { nearby, controls, personal } = useNearby(true);
  const local = useShops(0, "", !!nearby, nearby);
  // 回到首页重新计算偏好，离开后立即释放个性化结果。附近列表独立分页。
  const picks = useQuery({
    queryKey: ["/shop/of/recommendations", city, signed, personal],
    queryFn: ({ signal }) =>
      request<Shop[]>(
        "/shop/of/recommendations",
        { city, personal },
        "GET",
        undefined,
        signal,
      ),
    enabled: !nearby,
    gcTime: 0,
    staleTime: 0,
  });
  const items = nearby ? local.items : (picks.data ?? []);
  const hot = usePosts(false, !following);
  const feed = useFeed(following);
  const posts = following ? feed : hot;
  return (
    <>
      <Categories home />
      <section>
        <div className="between shopHeading discovery">
          <h2>
            {nearby
              ? (city || "") + "附近商家"
              : city
                ? city + "好店"
                : "推荐好店"}
          </h2>
          {controls}
          <Link className="row link" to="/shops">
            全部商户
            <ChevronRight size={16} />
          </Link>
        </div>
        <Status
          preview={!nearby}
          q={nearby ? local : picks}
          empty={
            !items.length
              ? nearby
                ? "范围内暂无商户，试试扩大距离或切换城市"
                : "暂无商户"
              : ""
          }
        >
          <div className={nearby ? "cards" : "cards picks"}>
            {items.map((s) => (
              <ShopCard shop={s} key={s.id} />
            ))}
          </div>
        </Status>
        {nearby && <More q={local} auto={false} />}
      </section>
      <section>
        <div className="between flex-wrap">
          <h2 className="row feedTabs">
            <button
              aria-pressed={!following}
              className={following ? "muted" : "active"}
              onClick={() => setParams({})}
            >
              热门探店
            </button>
            {signed ? (
              <button
                aria-pressed={following}
                className={following ? "active" : "muted"}
                onClick={() => setParams({ tab: "following" })}
              >
                关注动态
              </button>
            ) : (
              <Link
                className="muted"
                to="/login"
                state={{ from: "/?tab=following" }}
              >
                关注动态
              </Link>
            )}
          </h2>
          {following && (
            <button
              className="link"
              disabled={feed.isFetching}
              onClick={() => feed.refetch()}
            >
              刷新动态
            </button>
          )}
        </div>
        <Status
          q={posts}
          empty={
            !posts.items.length && !posts.hasNextPage
              ? following
                ? "暂无动态，关注作者后可在这里看到新笔记"
                : "还没有探店笔记"
              : ""
          }
        >
          <Posts items={posts.items} />
        </Status>
        <More q={posts} />
      </section>
    </>
  );
}
