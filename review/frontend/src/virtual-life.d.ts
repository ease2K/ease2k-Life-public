declare module "virtual:life-changelog" {
  const releases: ReturnType<typeof import("../changelog").parseChangelog>;
  export default releases;
}
