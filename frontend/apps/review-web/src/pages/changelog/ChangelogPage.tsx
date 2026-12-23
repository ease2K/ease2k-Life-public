import { useState } from "react";
import { Link } from "react-router-dom";
import { ArrowLeft } from "lucide-react";
import releases from "virtual:life-changelog";
import "../../styles/changelog.css";

const filters = [
  "全部",
  ...new Set(
    releases.flatMap(({ items }) => items.map((item) => item.audience)),
  ),
];

export default function Changelog() {
  const [filter, setFilter] = useState("全部");
  // 日期直接使用仓库记录，避免按访客时区转换后跨日。
  const visible = releases
    .map(({ date, items }) => ({
      date,
      items: items.filter(
        (item) => filter === "全部" || item.audience === filter,
      ),
    }))
    .filter(({ items }) => items.length);
  return (
    <div className="life-log">
      <title>更新日志 · ease2k Life</title>
      <Link to="/" className="back">
        <ArrowLeft size={17} />
        返回发现
      </Link>
      <h1>更新日志</h1>
      <p>按代码变更日期记录，实际可用时间以站点部署为准。</p>
      <div className="log-filters" role="group" aria-label="按使用角色筛选">
        {filters.map((name) => (
          <button
            key={name}
            aria-pressed={name === filter}
            onClick={() => setFilter(name)}
          >
            {name}
          </button>
        ))}
      </div>
      <div aria-live="polite">
        {visible.map(({ date, items }) => (
          <section className="log-day" key={date}>
            <h2>
              <time dateTime={date}>{date}</time>
            </h2>
            <ul>
              {items.map(({ kind, audience, text }) => (
                <li key={text}>
                  <span className="log-kind" data-kind={kind}>
                    {kind}
                  </span>
                  <p>
                    <strong>{audience}</strong>
                    {text}
                  </p>
                </li>
              ))}
            </ul>
          </section>
        ))}
      </div>
    </div>
  );
}
