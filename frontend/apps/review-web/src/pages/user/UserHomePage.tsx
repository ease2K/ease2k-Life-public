import { Link, useParams } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { UserCircle } from "lucide-react";
import {
  type PublicUser,
  usePosts,
  useSession,
  request,
  photos,
} from "../../api";
import {
  FollowButton,
  Back,
  More,
  Posts,
  Photo,
  Status,
} from "../../components/common/ui";

export function UserPage() {
  const id = Number(useParams().id),
    posts = usePosts();
  const q = useQuery({
    queryKey: ["user", id],
    queryFn: () =>
      request<{ city?: string; introduce?: string }>("/user/info/" + id),
  });
  const signed = useSession((state) => state.signed);
  const me = useQuery({
    queryKey: ["me"],
    queryFn: () => request<PublicUser>("/user/me"),
    enabled: signed,
  });
  const showCommon = signed && !!me.data && me.data.id !== id;
  const common = useQuery({
    queryKey: ["/follow/common", id],
    queryFn: ({ signal }) =>
      request<PublicUser[]>(
        "/follow/common/" + id,
        undefined,
        "GET",
        undefined,
        signal,
      ),
    enabled: showCommon,
  });
  const items = posts.items.filter((p) => p.userId === id),
    author = items[0];
  return (
    <>
      <Back />
      <div className="row">
        {author?.icon && (
          <Photo className="portrait" src={photos(author.icon)[0]} />
        )}
        <h1>{author?.name || "探店作者"}</h1>
        <FollowButton id={id} />
      </div>
      <p className="muted mt-3">
        {q.data?.city} {q.data?.introduce}
      </p>
      {showCommon && (
        <section>
          <h2>共同关注</h2>
          <Status q={common}>
            {common.data?.length ? (
              <div className="row flex-wrap">
                {common.data.map((user) => (
                  <Link
                    key={user.id}
                    className="row pill"
                    to={"/users/" + user.id}
                  >
                    {user.icon ? (
                      <Photo className="avatar" src={photos(user.icon)[0]} />
                    ) : (
                      <UserCircle />
                    )}
                    {user.nickName || "探店用户"}
                  </Link>
                ))}
              </div>
            ) : (
              <p className="muted">你们还没有共同关注的人</p>
            )}
          </Status>
        </section>
      )}
      <section>
        <h2>该作者的热门笔记</h2>
        <Status
          q={posts}
          empty={!items.length ? "已加载的热门笔记中暂无该作者的作品" : ""}
        >
          <Posts items={items} />
        </Status>
        <More auto={false} q={posts} />
      </section>
    </>
  );
}
