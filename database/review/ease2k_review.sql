-- 点评项目数据库初始化脚本

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ----------------------------
-- Table structure for tb_blog
-- ----------------------------
DROP TABLE IF EXISTS `tb_blog`;
CREATE TABLE `tb_blog`  (
  `id` bigint(20) UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `shop_id` bigint(20) NOT NULL COMMENT '商户id',
  `user_id` bigint(20) UNSIGNED NOT NULL COMMENT '用户id',
  `title` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '标题',
  `images` varchar(2048) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '探店的照片，最多9张，多张以\",\"隔开',
  `content` varchar(2048) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '探店的文字描述',
  `liked` int(8) UNSIGNED NULL DEFAULT 0 COMMENT '点赞数量',
  `comments` int(8) UNSIGNED NULL DEFAULT NULL COMMENT '评论数量',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 47 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci ROW_FORMAT = Compact;

-- 武汉、天津各 12 篇示例笔记，保留本地编号和北京时间。
SET @review_seed_tz = @@SESSION.time_zone;
SET SESSION time_zone = '+08:00';
INSERT INTO `tb_blog` (id,shop_id,user_id,title,images,content,liked,comments,create_time,update_time) VALUES
    (23, 1, 1, '武汉降温那天，我在江汉路多喝了一碗藕汤', 'https://qcloud.dpfile.com/pc/jiclIsCKmOI2arxKN1Uf0Hx3PucIJH8q0QSz-Z8llzcN56-_QiKuOvyio1OOxsRtFoXqu0G3iT2T27qat3WhLVEuLYk00OmSS1IdNpm8K8sG4JN9RIm2mTKcbLtc2o2vfCF2ubeXzk49OsGrXt_KYDCngOyCwZK-s3fqawWswzk.jpg', '两个人进江城里，刚坐下就纠结要不要再加个硬菜。幸好服务员拦住了。小份排骨藕汤端上来，一人盛两碗还有剩，藕块拿筷子一夹就开，断面能拉出细丝。\n\n汤底有一点胡椒味。同行的朋友喜欢蘸辣椒酱，我把最后几块藕压碎了拌饭。旁边那盘清炒菜薹反而最先光盘。', 0, 4, '2026-12-05 12:40:02', '2026-12-05 12:40:02'),
    (24, 9, 2, '鼓楼早市逛一圈，坐下喝碗锅巴菜', '/tianjin.svg', '鼓楼边这家小铺前面有两列队，一边摊煎饼，一边盛锅巴菜。绿豆面煎饼切成细条，淋热卤，再加麻酱、腐乳和香菜。\n\n我喜欢先吃浮在上面的几条，再把下面泡软的慢慢舀起来。配了半套煎饼果子，走去鼓楼的时候已经吃撑了。', 0, 4, '2026-12-05 20:04:02', '2026-12-05 20:04:02'),
    (25, 4, 4, '江滩散步走累了，等到一扇蓝色的窗', 'https://img.meituan.net/msmerchant/232f8fdf09050838bd33fb24e79f30f9606056.jpg', '晴川小院的窗边已经坐满，我们选了靠里的双人桌。天快黑的时候，江面从灰白变成深蓝，玻璃上倒映着桌边的小灯，坐里面也能看见。\n\n两个人分了一份牛排和一盘蘑菇意面。意面酱汁浓，配的酸黄瓜正好解腻。要是只想拍江景，饭后沿江走那一段更开阔。', 0, 4, '2026-12-06 12:12:02', '2026-12-06 12:12:02'),
    (26, 24, 5, '意式风情区的夜晚，听完一首歌再去海河边', '/tianjin.svg', '桥边夜航的窗台摆着几盏小灯，从外面看像一排亮着的船舱。我们进门时吉他手正在调弦，坐到第二排，刚好听完一组民谣。\n\n点了一杯青柠苏打，杯沿有一点咸味。散场后往河边走，朋友还在哼最后一首歌的副歌，谁也想不起歌名。', 0, 4, '2026-12-06 20:31:02', '2026-12-06 20:31:02'),
    (27, 2, 6, '汉口过早，热干面得站在碗边等', '/wuhan.svg', '水塔街转角闻到芝麻香，忍不住又排了一次队。早安三镇这碗面给的萝卜丁挺多，师傅把芝麻酱浇在最上面，我端到桌边赶紧从碗底往上翻。\n\n前几口咸香，放下筷子去买杯豆浆，回来面就有点黏了。下次我会先买喝的，再去端面。', 0, 4, '2026-12-07 12:53:02', '2026-12-07 12:53:02'),
    (28, 8, 1, '在小白楼吃家宴，四个人抢最后一块独面筋', '/tianjin.svg', '来津派家宴本来惦记着八珍豆腐，结果虾仁独面筋成了这桌最受欢迎的菜。面筋吸了汤汁，咬开还有一点弹性，拌白饭刚好。\n\n老爆三上桌要趁热，放凉以后味道就有点重。桌子间距不算宽，周末一家人聚餐想坐得松快些，可以早点到。', 0, 4, '2026-12-07 20:05:02', '2026-12-07 20:05:02'),
    (29, 16, 2, '西北湖第一次抱石，卡在最后一块黄色岩点', '/wuhan.svg', '汉口攀岩社的入门线看着只有几步，我爬到最后一个转身却连试了三次。旁边的小伙伴帮我拍了视频，回放才发现我一直在盯着手，没看见左脚边还有一块岩点。\n\n最后一次摸到终点，下来才感觉手心全是汗。休息区能看到整面墙，坐着看别人解同一条线也挺有意思。', 0, 4, '2026-12-08 12:10:02', '2026-12-08 12:10:02'),
    (30, 7, 4, '津湾广场两人份烤鱼，配菜我投宽粉一票', 'https://img.meituan.net/msmerchant/909434939a49b36f340523232924402166854.jpg', '海河鲜铺的蒜香烤鱼上桌时，鱼背上铺了厚厚一层蒜粒。我们先夹了两块带皮的，边上还脆，泡久了就慢慢软下来。\n\n宽粉压在鱼下面，翻出来时已经挂满汤汁。快吃完才想起加的生菜，稍微烫一下就捞，别把整盘都煮蔫了。', 0, 4, '2026-12-08 20:44:02', '2026-12-08 20:44:02'),
    (31, 19, 5, '光谷八人聚会，一场桌游玩到了天黑', '/wuhan.svg', '在一屋好友订了半天，出发前还排了电影、做饭和桌游三项。结果刚坐下就开了一局推理游戏，等大家复盘完，窗外已经黑了。\n\n长桌坐八个人刚好，投影墙那边有懒人沙发。厨房能摆下带来的零食和饮料，下次我一定记得带几个大夹子封袋。', 0, 4, '2026-12-09 12:34:02', '2026-12-09 12:34:02'),
    (32, 12, 6, '滨江道逛完街，拐去唱了一场下午场', 'https://p0.meituan.net/dpmerchantpic/63833f6ba0393e2e8722420ef33f3d40466664.jpg', '海河麦浪的包间灯光可以调亮，点歌时终于不用拿手机照菜单。我们从粤语老歌唱起，朋友偷偷把最后一首换成了生日歌。\n\n最舒服的是两支麦都没什么电流声。歌库里有几首现场版，想跟着原唱练的，记得看一眼版本再点。', 0, 4, '2026-12-09 20:19:02', '2026-12-09 20:19:02'),
    (33, 3, 1, '循礼门这盘豆丝，我想单独配一碗饭', 'https://p0.meituan.net/biztone/694233_1619500156517.jpeg', '在汉口灶台点了腊肉炒豆丝和清蒸武昌鱼。豆丝有几片贴着锅边煎得微卷，混着蒜苗和腊肉，边角最香。\n\n鱼肉嫩，酱油稍微重了一点，夹上面那层刚好。我们三个人又点了一盘时蔬，最后把豆丝打包当了夜宵。', 0, 4, '2026-12-10 12:07:02', '2026-12-10 12:07:02'),
    (34, 6, 2, '天津南市涮肉，第一盘先吃手切羊腿', 'https://img.meituan.net/msmerchant/e71a2d0d693b3033c15522c43e03f09198239.jpg', '津门巷的铜锅一上桌，先扔了两段葱进去。手切羊腿有厚薄，薄片卷起来就能捞，厚的多留一会儿，蘸点麻酱和韭菜花。\n\n最后煮的白菜意外受欢迎，连菜帮都甜。两个人点两盘肉再加一份烧饼，肚子已经没地方放糖蒜了。', 0, 4, '2026-12-10 20:10:02', '2026-12-10 20:10:02'),
    (35, 10, 4, '武汉周五晚上的歌单，从老歌唱到动画片', 'https://p0.meituan.net/joymerchant/a575fd4adb0b9099c5c410058148b307-674435191.jpg', '六个人在江城声场开了个中包，刚坐下都说今天嗓子不行。第一首前奏一响，站起来抢麦的就有三个。\n\n两支话筒音量差一点，调过以后合唱舒服多了。点歌屏能存队列，我们轮流一人两首，最后十分钟拿来合唱儿时动画主题曲。', 0, 4, '2026-12-11 12:22:02', '2026-12-11 12:22:02'),
    (36, 22, 5, '天津滨江道做了副短甲，像把海河的光留在指尖', '/tianjin.svg', '拿着海河夜景照片去指尖画室，原本想十个指头都做银色。试完色才发现整手太亮，最后只在两个无名指加了一道细细的银线。\n\n底色是偏灰的浅蓝，室内看很淡，走到日光下会透一点光。键盘敲起来和平时一样，短甲党很满意。', 0, 4, '2026-12-11 20:57:02', '2026-12-11 20:57:02'),
    (37, 18, 6, '青岛路的傍晚，从一小杯柑橘香开始', '/wuhan.svg', '落日码头靠窗的几张高脚凳正好朝着街口。我们坐下时天还亮，聊完上一段旅行，外面的路灯已经一盏盏亮起来。\n\n试了两种小杯，一款闻起来像剥开的橘子，另一款有烤面包的香气。朋友点了无酒精气泡水，配那盘胡椒薯角刚刚好。', 0, 4, '2026-12-12 12:40:02', '2026-12-12 12:40:02'),
    (38, 14, 1, '古文化街走到通北路，刚好赶上包子出笼', '/tianjin.svg', '津味坊的窗口有人在捏褶子，蒸笼一掀，玻璃上全是水汽。我们点了猪肉大葱和三鲜两种馅，端上来才发现外形几乎一样。\n\n肉馅的汤汁多，第一口咬大了差点流到袖子上。三鲜里能吃到虾仁，蘸一点醋正好。两个人又分了一碗小米粥。', 0, 4, '2026-12-12 20:33:02', '2026-12-12 20:33:02'),
    (39, 5, 2, '万松园的牛油锅，最后一盘留给苕粉', 'https://img.meituan.net/msmerchant/054b5de0ba0b50c18a620cc37482129a45739.jpg', '在沸点里坐到靠门的位置，锅一开，牛油和花椒的味道就往外跑。微辣对我来说已经很够，朋友坚持把毛肚都下在红锅那边。\n\n苕粉下得晚，吸足汤汁之后还带点韧劲。吃完发现外套也跟着涮了一遍，厚衣服最好先收起来。', 0, 4, '2026-12-13 12:57:02', '2026-12-13 12:57:02'),
    (40, 13, 4, '天津生日局，朋友把祝福藏进点歌顺序里', 'https://p1.meituan.net/merchantpic/598c83a8c0d06fe79ca01056e214d345875600.jpg', '津夜唱吧那天最有意思的事，是朋友把每首歌名的第一个字拼成了生日祝福。我们唱到一半才反应过来，赶紧把歌单拍了下来。\n\n包间有一张长桌，摆小蛋糕和几杯饮料还有余地。走廊拐角多，我出去接人绕回了前台两次。', 0, 4, '2026-12-13 20:02:02', '2026-12-13 20:02:02'),
    (41, 11, 5, '一个人去江汉路练歌，终于敢把副歌唱完', 'https://p0.meituan.net/dpmerchantpic/53e74b200211d68988a4f02ae9912c6c1076826.jpg', '在回音盒选了小包，门一关，外面步行街的声音就小了。一个人不用等切歌，我把同一段副歌反复唱了四遍，才发现降两个调轻松得多。\n\n自助屏第一次用得找一下伴奏按钮。小桌子放得下一杯饮料和手机，想摊开电脑看谱就有点勉强。', 0, 4, '2026-12-14 12:28:02', '2026-12-14 12:28:02'),
    (42, 20, 6, '在五大道走了两万步，坐下来才知道腿有多累', '/tianjin.svg', '从民园那边一路拍到成都道，看到津沐足道就进去歇了会儿。鞋一脱，才发现今天走路的距离已经比平常多了一倍。\n\n我选了靠窗的座位，中途把力度调轻了些。房间灯光偏暗，旁边的小桌刚好放杯茶。结束后出门，两个人默契地把下一站改成了最近的面馆。', 0, 4, '2026-12-14 20:43:02', '2026-12-14 20:43:02'),
    (43, 15, 1, '黎黄陂路剪短发，给理发师看了张睡醒照', '/wuhan.svg', '去一剪晴川之前，我特地拍了自己刚起床时翘起来的后脑勺。理发师看完，把发尾留到刚好能别在耳后的长度，后颈修得比较干净。\n\n第二天洗完自然吹干，一侧还是有点翘，但用手顺着压一会儿就好了。对每天赶早八的人来说，能少用一次夹板就很开心。', 0, 4, '2026-12-15 12:57:02', '2026-12-15 12:57:02'),
    (44, 21, 2, '睦南道的一小时，手机留在储物柜里', '/tianjin.svg', '海棠舒颜进门先让选香味，我闻了一圈，最后挑了最淡的那款。房间里只有一点背景音乐，做护理前会先问水温和灯光要不要调。\n\n最喜欢的是结束以后还有时间慢慢整理头发。走到门口翻手机，才发现这一小时连消息都没看过。', 0, 4, '2026-12-15 20:42:02', '2026-12-15 20:42:02'),
    (45, 17, 4, '带娃逛武广，最受欢迎的是一艘木头船', '/wuhan.svg', '小船长亲子乐园里有滑梯和积木区，孩子却在那艘小船上待了快四十分钟。几个小朋友轮流掌舵，把一篮子积木从船头运到船尾。\n\n家长座位能看见大半个场地，船舱里面有个视线死角，我后来干脆坐在旁边一起搭码头。走的时候孩子还在问下次能不能接着搭。', 0, 4, '2026-12-16 12:34:02', '2026-12-16 12:34:02'),
    (46, 23, 5, '南开下课后的双打局，输球的人负责捡球', '/tianjin.svg', '约了四个人去津动羽毛球馆，刚开场还在研究站位，后来全场都在笑谁又把球打到了隔壁。顶灯在边线外侧，抬头接高远球时没怎么晃眼。\n\n一小时打了三局，最忙的是最后十分钟的轮换。场边有长凳，水杯和拍包能放在一起，临走时差点把一桶新球落下。', 0, 4, '2026-12-16 20:49:02', '2026-12-16 20:49:02');

-- ----------------------------
-- Table structure for tb_blog_comments
-- ----------------------------
DROP TABLE IF EXISTS `tb_blog_comments`;
CREATE TABLE `tb_blog_comments`  (
  `id` bigint(20) UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint(20) UNSIGNED NOT NULL COMMENT '用户id',
  `blog_id` bigint(20) UNSIGNED NOT NULL COMMENT '探店id',
  `parent_id` bigint(20) UNSIGNED NOT NULL COMMENT '关联的1级评论id，如果是一级评论，则值为0',
  `answer_id` bigint(20) UNSIGNED NOT NULL COMMENT '回复的评论id',
  `content` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '回复的内容',
  `liked` int(8) UNSIGNED NULL DEFAULT NULL COMMENT '点赞数',
  `status` tinyint(1) UNSIGNED NULL DEFAULT NULL COMMENT '状态，0：正常，1：被举报，2：禁止查看',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 97 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci ROW_FORMAT = Compact;

-- 每篇有两条一级评论、作者回复和追评，追评与作者回复属于同一楼层。
INSERT INTO `tb_blog_comments` (id,user_id,blog_id,parent_id,answer_id,content,liked,status,create_time,update_time) VALUES
    (1, 2, 23, 0, 0, '是粉藕吗？我总吃到脆的。', 0, 0, '2026-12-05 12:58:02', '2026-12-05 12:58:02'),
    (2, 1, 23, 1, 1, '这锅是粉的，最中间几块尤其绵。', 0, 0, '2026-12-05 13:19:02', '2026-12-05 13:19:02'),
    (3, 2, 23, 1, 2, '收到，我妈就喜欢这种口感。', 0, 0, '2026-12-05 13:45:02', '2026-12-05 13:45:02'),
    (4, 5, 23, 0, 0, '我上次还点了藕夹，吃到最后才发现一桌都是藕。', 0, 0, '2026-12-05 15:04:02', '2026-12-05 15:04:02'),
    (5, 4, 24, 0, 0, '第一次吃，锅巴菜是脆的吗？', 0, 0, '2026-12-05 20:21:02', '2026-12-05 20:21:02'),
    (6, 2, 24, 5, 5, '刚浇卤时有点韧，放一会儿就软了，跟米锅巴口感很不一样。', 0, 0, '2026-12-05 20:46:02', '2026-12-05 20:46:02'),
    (7, 4, 24, 5, 6, '原来是绿豆面做的，明早就去试。', 0, 0, '2026-12-05 21:25:02', '2026-12-05 21:25:02'),
    (8, 6, 24, 0, 0, '我习惯配个芝麻烧饼，掰开蘸碗底的卤。', 0, 0, '2026-12-05 22:18:02', '2026-12-05 22:18:02'),
    (9, 2, 25, 0, 0, '室内能看到江上的船吗？', 0, 0, '2026-12-06 12:30:02', '2026-12-06 12:30:02'),
    (10, 4, 25, 9, 9, '靠窗看得清些，我们坐里面能看到船灯。', 0, 0, '2026-12-06 12:38:02', '2026-12-06 12:38:02'),
    (11, 2, 25, 9, 10, '那我打算吃完再去江边拍。', 0, 0, '2026-12-06 13:49:02', '2026-12-06 13:49:02'),
    (12, 1, 25, 0, 0, '意面分量比想象中大，上次一个人点了两道没吃完。', 0, 0, '2026-12-06 15:12:02', '2026-12-06 15:12:02'),
    (13, 4, 26, 0, 0, '每晚都有现场演出吗？', 0, 0, '2026-12-06 20:44:02', '2026-12-06 20:44:02'),
    (14, 5, 26, 13, 13, '我们是周六去的，门口黑板上写着当晚的曲目。', 0, 0, '2026-12-06 21:20:02', '2026-12-06 21:20:02'),
    (15, 4, 26, 13, 14, '下次我先拍张黑板，就不怕忘歌名了。', 0, 0, '2026-12-06 21:53:02', '2026-12-06 21:53:02'),
    (16, 1, 26, 0, 0, '第二排的位置真好，坐最前面反而一直在看吉他手的手指。', 0, 0, '2026-12-06 23:11:02', '2026-12-06 23:11:02'),
    (17, 5, 27, 0, 0, '能不要葱和辣油吗？', 0, 0, '2026-12-07 12:59:02', '2026-12-07 12:59:02'),
    (18, 6, 27, 17, 17, '能，递碗前说一声，配料是现加的。', 0, 0, '2026-12-07 13:16:02', '2026-12-07 13:16:02'),
    (19, 5, 27, 17, 18, '那我就只加酸豆角和萝卜丁。', 0, 0, '2026-12-07 14:08:02', '2026-12-07 14:08:02'),
    (20, 4, 27, 0, 0, '先买豆浆这句太真实了，拍完照面都拌不动了。', 0, 0, '2026-12-07 15:46:02', '2026-12-07 15:46:02'),
    (21, 2, 28, 0, 0, '面筋会不会很甜？', 0, 0, '2026-12-07 20:15:02', '2026-12-07 20:15:02'),
    (22, 1, 28, 21, 21, '有一点回甜，整体还是咸鲜口。', 0, 0, '2026-12-07 20:51:02', '2026-12-07 20:51:02'),
    (23, 2, 28, 21, 22, '那我爸应该能接受，他特别爱吃虾仁。', 0, 0, '2026-12-07 21:41:02', '2026-12-07 21:41:02'),
    (24, 5, 28, 0, 0, '八珍豆腐也值得点，底下那层豆腐外皮还有点焦香。', 0, 0, '2026-12-07 22:54:02', '2026-12-07 22:54:02'),
    (25, 5, 29, 0, 0, '没有自己的攀岩鞋怎么办？', 0, 0, '2026-12-08 12:20:02', '2026-12-08 12:20:02'),
    (26, 2, 29, 25, 25, '前台有租鞋，我试了两双才找到合适的。', 0, 0, '2026-12-08 12:37:02', '2026-12-08 12:37:02'),
    (27, 5, 29, 25, 26, '那我带双袜子轻装过去。', 0, 0, '2026-12-08 13:29:02', '2026-12-08 13:29:02'),
    (28, 4, 29, 0, 0, '我也卡过那个转身，换个方向看路线突然就懂了。', 0, 0, '2026-12-08 13:56:02', '2026-12-08 13:56:02'),
    (29, 1, 30, 0, 0, '蒜香口味也有辣椒吗？', 0, 0, '2026-12-08 20:57:02', '2026-12-08 20:57:02'),
    (30, 4, 30, 29, 29, '有几段干辣椒，点单时可以问问能不能去掉。', 0, 0, '2026-12-08 21:19:02', '2026-12-08 21:19:02'),
    (31, 1, 30, 29, 30, '谢谢，跟家里人去还是提前说一声。', 0, 0, '2026-12-08 21:45:02', '2026-12-08 21:45:02'),
    (32, 6, 30, 0, 0, '喜欢吃脆鱼皮的记得先夹尾巴那块。', 0, 0, '2026-12-08 23:12:02', '2026-12-08 23:12:02'),
    (33, 2, 31, 0, 0, '桌游要自己带吗？', 0, 0, '2026-12-09 12:51:02', '2026-12-09 12:51:02'),
    (34, 5, 31, 33, 33, '柜子里有几盒，我们玩的那套是朋友自己带的。', 0, 0, '2026-12-09 13:21:02', '2026-12-09 13:21:02'),
    (35, 2, 31, 33, 34, '那我带套熟悉规则的，省得现场读半天说明。', 0, 0, '2026-12-09 13:50:02', '2026-12-09 13:50:02'),
    (36, 6, 31, 0, 0, '推理局最费时间的永远是结束后那一轮复盘。', 0, 0, '2026-12-09 15:25:02', '2026-12-09 15:25:02'),
    (37, 2, 32, 0, 0, '下午去排队久吗？', 0, 0, '2026-12-09 20:33:02', '2026-12-09 20:33:02'),
    (38, 6, 32, 37, 37, '工作日两点到的，前台登记完就进去了。', 0, 0, '2026-12-09 21:06:02', '2026-12-09 21:06:02'),
    (39, 2, 32, 37, 38, '那我挑个调休日去，周末估计人多。', 0, 0, '2026-12-09 21:55:02', '2026-12-09 21:55:02'),
    (40, 4, 32, 0, 0, '现场版有时候前奏特别长，我们拿来当喝水时间。', 0, 0, '2026-12-09 22:05:02', '2026-12-09 22:05:02'),
    (41, 4, 33, 0, 0, '豆丝是软的还是那种炸脆的？', 0, 0, '2026-12-10 12:22:02', '2026-12-10 12:22:02'),
    (42, 1, 33, 41, 41, '中间软，只有贴锅的一面有点脆。', 0, 0, '2026-12-10 12:38:02', '2026-12-10 12:38:02'),
    (43, 4, 33, 41, 42, '懂了，就是小时候家里煎的那种！', 0, 0, '2026-12-10 13:34:02', '2026-12-10 13:34:02'),
    (44, 5, 33, 0, 0, '我喜欢把豆丝留一点，第二天早上打个鸡蛋一起煎。', 0, 0, '2026-12-10 13:53:02', '2026-12-10 13:53:02'),
    (45, 6, 34, 0, 0, '麻酱是调好端上来的吗？', 0, 0, '2026-12-10 20:16:02', '2026-12-10 20:16:02'),
    (46, 2, 34, 45, 45, '有一小碗底酱，韭菜花和腐乳可以自己加。', 0, 0, '2026-12-10 20:32:02', '2026-12-10 20:32:02'),
    (47, 6, 34, 45, 46, '我喜欢多放腐乳，咸一点配白菜。', 0, 0, '2026-12-10 21:28:02', '2026-12-10 21:28:02'),
    (48, 1, 34, 0, 0, '糖蒜得一开始就吃，我能就着羊肉吃掉半头。', 0, 0, '2026-12-10 23:01:02', '2026-12-10 23:01:02'),
    (49, 2, 35, 0, 0, '六个人坐中包挤吗？', 0, 0, '2026-12-11 12:26:02', '2026-12-11 12:26:02'),
    (50, 4, 35, 49, 49, '沙发刚好够坐，放完背包过道就有点窄了。', 0, 0, '2026-12-11 12:47:02', '2026-12-11 12:47:02'),
    (51, 2, 35, 49, 50, '那我们七个人还是问问大包吧。', 0, 0, '2026-12-11 13:53:02', '2026-12-11 13:53:02'),
    (52, 5, 35, 0, 0, '一人两首这个规则好，我们上次有人连点了半页。', 0, 0, '2026-12-11 15:21:02', '2026-12-11 15:21:02'),
    (53, 2, 36, 0, 0, '银线是贴上去的还是画的？', 0, 0, '2026-12-11 21:13:02', '2026-12-11 21:13:02'),
    (54, 5, 36, 53, 53, '用细笔画的，画完让我看了两只手的宽度。', 0, 0, '2026-12-11 21:19:02', '2026-12-11 21:19:02'),
    (55, 2, 36, 53, 54, '想试试配奶白色，应该也很干净。', 0, 0, '2026-12-11 22:17:02', '2026-12-11 22:17:02'),
    (56, 4, 36, 0, 0, '自然光下试色太有必要了，店里暖灯看什么都偏黄。', 0, 0, '2026-12-11 23:38:02', '2026-12-11 23:38:02'),
    (57, 4, 37, 0, 0, '想找个能聊天的地方，音乐响吗？', 0, 0, '2026-12-12 12:55:02', '2026-12-12 12:55:02'),
    (58, 6, 37, 57, 57, '我们六点多到，靠窗说话不用提高音量。', 0, 0, '2026-12-12 13:05:02', '2026-12-12 13:05:02'),
    (59, 4, 37, 57, 58, '那就早点去，吃完还能沿江散步。', 0, 0, '2026-12-12 14:14:02', '2026-12-12 14:14:02'),
    (60, 2, 37, 0, 0, '薯角配的酸奶油酱很好吃，我后来又要了一小碟。', 0, 0, '2026-12-12 15:27:02', '2026-12-12 15:27:02'),
    (61, 2, 38, 0, 0, '喜欢薄皮的能吃得惯吗？', 0, 0, '2026-12-12 20:39:02', '2026-12-12 20:39:02'),
    (62, 1, 38, 61, 61, '皮有点蓬松，底部稍厚，跟灌汤包不太一样。', 0, 0, '2026-12-12 21:01:02', '2026-12-12 21:01:02'),
    (63, 2, 38, 61, 62, '我就喜欢底下沾了汤汁的那块。', 0, 0, '2026-12-12 21:56:02', '2026-12-12 21:56:02'),
    (64, 4, 38, 0, 0, '刚出笼千万别急，我上次第一口就烫到了。', 0, 0, '2026-12-12 23:13:02', '2026-12-12 23:13:02'),
    (65, 6, 39, 0, 0, '有不辣的汤底一起拼吗？', 0, 0, '2026-12-13 13:12:02', '2026-12-13 13:12:02'),
    (66, 2, 39, 65, 65, '我们拼了番茄锅，煮玉米很甜。', 0, 0, '2026-12-13 13:36:02', '2026-12-13 13:36:02'),
    (67, 6, 39, 65, 66, '太好了，可以把不吃辣的室友带上了。', 0, 0, '2026-12-13 13:58:02', '2026-12-13 13:58:02'),
    (68, 5, 39, 0, 0, '我每次都会多点一份苕粉，跟油碟很搭。', 0, 0, '2026-12-13 15:16:02', '2026-12-13 15:16:02'),
    (69, 1, 40, 0, 0, '能自己带蛋糕进去吗？', 0, 0, '2026-12-13 20:11:02', '2026-12-13 20:11:02'),
    (70, 4, 40, 69, 69, '我们提前打电话问过，那天带的是小蛋糕。', 0, 0, '2026-12-13 20:35:02', '2026-12-13 20:35:02'),
    (71, 1, 40, 69, 70, '谢谢提醒，我也先问问再订。', 0, 0, '2026-12-13 21:34:02', '2026-12-13 21:34:02'),
    (72, 2, 40, 0, 0, '这个藏头歌单我学会了，得先看看朋友名字好不好凑。', 0, 0, '2026-12-13 22:24:02', '2026-12-13 22:24:02'),
    (73, 1, 41, 0, 0, '隔壁包间的声音明显吗？', 0, 0, '2026-12-14 12:46:02', '2026-12-14 12:46:02'),
    (74, 5, 41, 73, 73, '停歌时能听到一点低音，放伴奏后基本听不见。', 0, 0, '2026-12-14 13:03:02', '2026-12-14 13:03:02'),
    (75, 1, 41, 73, 74, '我就是怕自己跑调传到隔壁去。', 0, 0, '2026-12-14 13:49:02', '2026-12-14 13:49:02'),
    (76, 6, 41, 0, 0, '独唱最大的问题是没人帮忙唱高音，降调真的管用。', 0, 0, '2026-12-14 15:02:02', '2026-12-14 15:02:02'),
    (77, 5, 42, 0, 0, '两个人可以坐一起吗？', 0, 0, '2026-12-14 20:50:02', '2026-12-14 20:50:02'),
    (78, 6, 42, 77, 77, '我们去的时候有连着的两个位置，前台帮忙安排了。', 0, 0, '2026-12-14 21:24:02', '2026-12-14 21:24:02'),
    (79, 5, 42, 77, 78, '我准备带妈妈去，先约个双人位。', 0, 0, '2026-12-14 22:17:02', '2026-12-14 22:17:02'),
    (80, 4, 42, 0, 0, '五大道太容易走过头了，每个路口都想拐进去看看。', 0, 0, '2026-12-14 23:26:02', '2026-12-14 23:26:02'),
    (81, 4, 43, 0, 0, '剪之前会先沟通刘海长度吗？', 0, 0, '2026-12-15 13:05:02', '2026-12-15 13:05:02'),
    (82, 1, 43, 81, 81, '会，先留到眉毛下面，吹干以后又修了一次。', 0, 0, '2026-12-15 13:21:02', '2026-12-15 13:21:02'),
    (83, 4, 43, 81, 82, '这个顺序好，我的刘海一干就往上缩。', 0, 0, '2026-12-15 14:20:02', '2026-12-15 14:20:02'),
    (84, 6, 43, 0, 0, '睡醒照很实用，我准备再补一张戴眼镜的侧面照。', 0, 0, '2026-12-15 15:51:02', '2026-12-15 15:51:02'),
    (85, 6, 44, 0, 0, '不太喜欢香味，可以不选吗？', 0, 0, '2026-12-15 20:59:02', '2026-12-15 20:59:02'),
    (86, 2, 44, 85, 85, '当时也给了我无香的选项，预约时可以先说。', 0, 0, '2026-12-15 21:17:02', '2026-12-15 21:17:02'),
    (87, 6, 44, 85, 86, '太好了，我对浓花香有点受不了。', 0, 0, '2026-12-15 21:50:02', '2026-12-15 21:50:02'),
    (88, 1, 44, 0, 0, '我每次都很在意整理区有没有镜子和梳子。', 0, 0, '2026-12-15 22:54:02', '2026-12-15 22:54:02'),
    (89, 1, 45, 0, 0, '推车能放在入口附近吗？', 0, 0, '2026-12-16 12:41:02', '2026-12-16 12:41:02'),
    (90, 4, 45, 89, 89, '我们把折叠车放在入口旁边的停放区了。', 0, 0, '2026-12-16 13:05:02', '2026-12-16 13:05:02'),
    (91, 1, 45, 89, 90, '那就好，带两个包再推车实在腾不出手。', 0, 0, '2026-12-16 13:48:02', '2026-12-16 13:48:02'),
    (92, 5, 45, 0, 0, '我家也是，明明冲着滑梯去的，最后在积木区坐了一下午。', 0, 0, '2026-12-16 15:03:02', '2026-12-16 15:03:02'),
    (93, 1, 46, 0, 0, '只有两个人去能现场拼场吗？', 0, 0, '2026-12-16 21:04:02', '2026-12-16 21:04:02'),
    (94, 5, 46, 93, 93, '我们是自己约齐的，看到门口公告板上有约球信息。', 0, 0, '2026-12-16 21:29:02', '2026-12-16 21:29:02'),
    (95, 1, 46, 93, 94, '那我下回先看看公告板。', 0, 0, '2026-12-16 22:00:02', '2026-12-16 22:00:02'),
    (96, 6, 46, 0, 0, '四个人订一小时真的太短了，刚热开就到点。', 0, 0, '2026-12-16 23:04:02', '2026-12-16 23:04:02');
SET SESSION time_zone = @review_seed_tz;

-- ----------------------------
-- Table structure for tb_follow
-- ----------------------------
DROP TABLE IF EXISTS `tb_follow`;
CREATE TABLE `tb_follow`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint(20) UNSIGNED NOT NULL COMMENT '用户id',
  `follow_user_id` bigint(20) UNSIGNED NOT NULL COMMENT '关联的用户id',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `uk_user_follow` (`user_id`, `follow_user_id`),
  KEY `idx_follow_user` (`follow_user_id`, `user_id`)
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci ROW_FORMAT = Compact;

-- tb_follow 初始数据

-- ----------------------------
-- Table structure for tb_seckill_voucher
-- ----------------------------
DROP TABLE IF EXISTS `tb_seckill_voucher`;
CREATE TABLE `tb_seckill_voucher`  (
  `voucher_id` bigint(20) UNSIGNED NOT NULL COMMENT '关联的优惠券的id',
  `stock` int(8) NOT NULL COMMENT '库存',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `begin_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '生效时间',
  `end_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '失效时间',
  `update_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`voucher_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '秒杀优惠券表，与优惠券是一对一关系' ROW_FORMAT = Compact;

-- tb_seckill_voucher 初始数据

-- ----------------------------
-- Table structure for tb_shop
-- ----------------------------
DROP TABLE IF EXISTS `tb_shop`;
CREATE TABLE `tb_shop`  (
  `id` bigint(20) UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '商铺名称',
  `type_id` bigint(20) UNSIGNED NOT NULL COMMENT '商铺类型的id',
  `images` varchar(1024) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '商铺图片，多个图片以\',\'隔开',
  `city` varchar(64) NULL DEFAULT NULL COMMENT '城市名，不带末尾的市',
  `area` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '商圈，例如陆家嘴',
  `address` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '地址',
  `x` double UNSIGNED NOT NULL COMMENT '经度',
  `y` double UNSIGNED NOT NULL COMMENT '维度',
  `avg_price` bigint(10) UNSIGNED NULL DEFAULT NULL COMMENT '均价，取整数',
  `sold` int(10) UNSIGNED ZEROFILL NOT NULL COMMENT '销量',
  `comments` int(10) UNSIGNED ZEROFILL NOT NULL COMMENT '评论数量',
  `score` int(2) UNSIGNED ZEROFILL NOT NULL COMMENT '评分，1~5分，乘10保存，避免小数',
  `open_hours` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '营业时间，例如 10:00-22:00',
  `create_time` timestamp NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` timestamp NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  INDEX `idx_shop_city_type` (`city`, `type_id`),
  INDEX `foreign_key_type`(`type_id`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 26 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci ROW_FORMAT = Compact;

-- tb_shop 初始数据
-- 武汉和天津虚构商铺，地址、坐标、评分及图片仅用于演示。
INSERT INTO `tb_shop` VALUES (1, '江城里·藕汤小馆', 1, 'https://qcloud.dpfile.com/pc/jiclIsCKmOI2arxKN1Uf0Hx3PucIJH8q0QSz-Z8llzcN56-_QiKuOvyio1OOxsRtFoXqu0G3iT2T27qat3WhLVEuLYk00OmSS1IdNpm8K8sG4JN9RIm2mTKcbLtc2o2vfCF2ubeXzk49OsGrXt_KYDCngOyCwZK-s3fqawWswzk.jpg,https://qcloud.dpfile.com/pc/IOf6VX3qaBgFXFVgp75w-KKJmWZjFc8GXDU8g9bQC6YGCpAmG00QbfT4vCCBj7njuzFvxlbkWx5uwqY2qcjixFEuLYk00OmSS1IdNpm8K8sG4JN9RIm2mTKcbLtc2o2vmIU_8ZGOT1OjpJmLxG6urQ.jpg', '武汉', '江汉路', '江汉区江汉路步行街 86 号', 114.292510, 30.582340, 68, 1126, 211, 47, '10:30-21:30', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (2, '早安三镇·热干面', 1, '/wuhan.svg', '武汉', '水塔街', '江汉区前进五路 28 号', 114.287410, 30.580620, 13, 1887, 338, 46, '06:00-14:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (3, '汉口灶台·家常鄂菜', 1, 'https://p0.meituan.net/biztone/694233_1619500156517.jpeg,https://img.meituan.net/msmerchant/876ca8983f7395556eda9ceb064e6bc51840883.png,https://img.meituan.net/msmerchant/86a76ed53c28eff709a36099aefe28b51554088.png', '武汉', '循礼门', '江汉区京汉大道 712 号', 114.285530, 30.587680, 75, 2648, 465, 45, '11:00-22:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (4, '晴川小院·江景西餐', 1, 'https://img.meituan.net/msmerchant/232f8fdf09050838bd33fb24e79f30f9606056.jpg,https://qcloud.dpfile.com/pc/rDe48Xe15nQOHCcEEkmKUp5wEKWbimt-HDeqYRWsYJseXNncvMiXbuED7x1tXqN4uzFvxlbkWx5uwqY2qcjixFEuLYk00OmSS1IdNpm8K8sG4JN9RIm2mTKcbLtc2o2vmIU_8ZGOT1OjpJmLxG6urQ.jpg', '武汉', '汉口江滩', '江岸区沿江大道 156 号', 114.302150, 30.588210, 168, 3409, 592, 48, '11:30-22:30', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (5, '沸点里·牛油火锅', 1, 'https://img.meituan.net/msmerchant/054b5de0ba0b50c18a620cc37482129a45739.jpg,https://img.meituan.net/msmerchant/59b7eff9b60908d52bd4aea9ff356e6d145920.jpg,https://qcloud.dpfile.com/pc/Qe2PTEuvtJ5skpUXKKoW9OQ20qc7nIpHYEqJGBStJx0mpoyeBPQOJE4vOdYZwm9AuzFvxlbkWx5uwqY2qcjixFEuLYk00OmSS1IdNpm8K8sG4JN9RIm2mTKcbLtc2o2vmIU_8ZGOT1OjpJmLxG6urQ.jpg', '武汉', '万松园', '江汉区万松园路 92 号', 114.264860, 30.592760, 98, 4170, 719, 46, '11:00-23:30', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (6, '津门巷·老味涮肉', 1, 'https://img.meituan.net/msmerchant/e71a2d0d693b3033c15522c43e03f09198239.jpg,https://img.meituan.net/msmerchant/9f8a966d60ffba00daf35458522273ca658239.jpg,https://img.meituan.net/msmerchant/ef9ca5ef6c05d381946fe4a9aa7d9808554502.jpg', '天津', '南市', '和平区荣业大街 118 号', 117.184650, 39.133820, 92, 4931, 846, 47, '11:00-22:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (7, '海河鲜铺·烤鱼', 1, 'https://img.meituan.net/msmerchant/909434939a49b36f340523232924402166854.jpg,https://img.meituan.net/msmerchant/32fd2425f12e27db0160e837461c10303700032.jpg,https://img.meituan.net/msmerchant/f7022258ccb8dabef62a0514d3129562871160.jpg', '天津', '津湾广场', '和平区滨江道 12 号', 117.204310, 39.131050, 85, 792, 973, 45, '10:30-22:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (8, '小白楼·津派家宴', 1, '/tianjin.svg', '天津', '小白楼', '和平区曲阜道 36 号', 117.213610, 39.117950, 89, 1553, 120, 48, '11:00-21:30', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (9, '鼓楼边·锅巴菜与煎饼', 1, '/tianjin.svg', '天津', '鼓楼', '南开区鼓楼东街 26 号', 117.181260, 39.141570, 16, 2314, 247, 46, '05:30-13:30', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (10, '江城声场 KTV', 2, 'https://p0.meituan.net/joymerchant/a575fd4adb0b9099c5c410058148b307-674435191.jpg,https://p0.meituan.net/merchantpic/68f11bf850e25e437c5f67decfd694ab2541634.jpg,https://p0.meituan.net/dpdeal/cb3a12225860ba2875e4ea26c6d14fcc197016.jpg', '武汉', '武广', '江汉区解放大道 688 号 5 层', 114.271210, 30.583860, 65, 3075, 374, 44, '12:00-02:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (11, '回音盒自助 KTV', 2, 'https://p0.meituan.net/dpmerchantpic/53e74b200211d68988a4f02ae9912c6c1076826.jpg,https://qcloud.dpfile.com/pc/4iWtIvzLzwM2MGgyPu1PCDb4SWEaKqUeHm--YAt1EwR5tn8kypBcqNwHnjg96EvT_Gd2X_f-v9T8Yj4uLt25Gg.jpg,https://qcloud.dpfile.com/pc/WZsJWRI447x1VG2x48Ujgu7vwqksi_9WitdKI4j3jvIgX4MZOpGNaFtM93oSSizbGybIjx5eX6WNgCPvcASYAw.jpg', '武汉', '江汉路', '江汉区中山大道 780 号 4 层', 114.291310, 30.581560, 52, 3836, 501, 46, '11:00-03:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (12, '海河麦浪 KTV', 2, 'https://p0.meituan.net/dpmerchantpic/63833f6ba0393e2e8722420ef33f3d40466664.jpg,https://p0.meituan.net/dpmerchantpic/ae3c94cc92c529c4b1d7f68cebed33fa105810.png,', '天津', '滨江道', '和平区滨江道 192 号 6 层', 117.196070, 39.126610, 69, 4597, 628, 45, '12:00-02:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (13, '津夜唱吧 KTV', 2, 'https://p1.meituan.net/merchantpic/598c83a8c0d06fe79ca01056e214d345875600.jpg,https://qcloud.dpfile.com/pc/HhvI0YyocYHRfGwJWqPQr34hRGRl4cWdvlNwn3dqghvi4WXlM2FY1te0-7pE3Wb9_Gd2X_f-v9T8Yj4uLt25Gg.jpg,https://qcloud.dpfile.com/pc/F5ZVzZaXFE27kvQzPnaL4V8O9QCpVw2nkzGrxZE8BqXgkfyTpNExfNG5CEPQX4pjGybIjx5eX6WNgCPvcASYAw.jpg', '天津', '大悦城', '南开区南门外大街 16 号 5 层', 117.177860, 39.134230, 58, 458, 755, 43, '11:00-02:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (14, '津味坊·手工包子', 1, '/tianjin.svg', '天津', '古文化街', '南开区通北路 58 号', 117.190640, 39.144360, 32, 1219, 882, 47, '07:00-20:30', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (15, '一剪晴川发型室', 3, '/wuhan.svg', '武汉', '黎黄陂路', '江岸区黎黄陂路 33 号', 114.298660, 30.589880, 88, 1980, 1009, 45, '10:00-21:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (16, '汉口攀岩社', 4, '/wuhan.svg', '武汉', '西北湖', '江汉区建设大道 648 号', 114.270420, 30.601450, 79, 2741, 156, 48, '09:00-22:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (17, '小船长亲子乐园', 7, '/wuhan.svg', '武汉', '武广', '江汉区武商路 19 号 3 层', 114.269720, 30.581240, 108, 3502, 283, 46, '09:30-20:30', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (18, '落日码头精酿', 8, '/wuhan.svg', '武汉', '青岛路', '江岸区青岛路 17 号', 114.296250, 30.585130, 86, 4263, 410, 47, '17:00-01:30', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (19, '一屋好友轰趴馆', 9, '/wuhan.svg', '武汉', '光谷', '洪山区珞喻路 768 号', 114.399570, 30.506820, 118, 5024, 537, 44, '10:00-23:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (20, '津沐足道', 5, '/tianjin.svg', '天津', '五大道', '和平区成都道 38 号', 117.203250, 39.114960, 119, 885, 664, 46, '11:00-01:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (21, '海棠舒颜 SPA', 6, '/tianjin.svg', '天津', '五大道', '和平区睦南道 78 号', 117.201680, 39.109520, 238, 1646, 791, 48, '10:00-21:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (22, '指尖画室美甲', 10, '/tianjin.svg', '天津', '滨江道', '和平区山西路 108 号', 117.195520, 39.123380, 96, 2407, 918, 45, '10:00-21:30', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (23, '津动羽毛球馆', 4, '/tianjin.svg', '天津', '南开大学', '南开区卫津路 96 号', 117.172210, 39.106230, 48, 3168, 1045, 47, '08:00-22:00', DEFAULT, DEFAULT);
INSERT INTO `tb_shop` VALUES (24, '桥边夜航酒馆', 8, '/tianjin.svg', '天津', '意式风情区', '河北区自由道 46 号', 117.198610, 39.137450, 99, 3929, 192, 46, '17:30-02:00', DEFAULT, DEFAULT);
-- 原单店外卖项目的测试商户。位置仅用于演示，人均参考示例午餐套餐，不预填评价。
INSERT INTO `tb_shop` (id, name, type_id, images, city, area, address, x, y, avg_price, sold, comments, score, open_hours) VALUES (25, 'ease2k-Takeout', 1, '/customer-kitchen.webp', '武汉', '南湖', '武汉市洪山区南湖片区（虚拟餐厅）', 114.350000, 30.480000, 15, 0, 0, 0, '以点餐页营业状态为准');

-- ----------------------------
-- Table structure for tb_shop_type
-- ----------------------------
DROP TABLE IF EXISTS `tb_shop_type`;
CREATE TABLE `tb_shop_type`  (
  `id` bigint(20) UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '类型名称',
  `icon` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '图标',
  `sort` int(3) UNSIGNED NULL DEFAULT NULL COMMENT '顺序',
  `create_time` timestamp NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` timestamp NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 11 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci ROW_FORMAT = Compact;

-- tb_shop_type 初始数据
INSERT INTO `tb_shop_type` VALUES (1, '美食', '/types/ms.png', 1, '2021-12-22 20:17:47', '2021-12-23 11:24:31');
INSERT INTO `tb_shop_type` VALUES (2, 'KTV', '/types/KTV.png', 2, '2021-12-22 20:18:27', '2021-12-23 11:24:31');
INSERT INTO `tb_shop_type` VALUES (3, '丽人·美发', '/types/lrmf.png', 3, '2021-12-22 20:18:48', '2021-12-23 11:24:31');
INSERT INTO `tb_shop_type` VALUES (4, '健身运动', '/types/jsyd.png', 10, '2021-12-22 20:19:04', '2021-12-23 11:24:31');
INSERT INTO `tb_shop_type` VALUES (5, '按摩·足疗', '/types/amzl.png', 5, '2021-12-22 20:19:27', '2021-12-23 11:24:31');
INSERT INTO `tb_shop_type` VALUES (6, '美容SPA', '/types/spa.png', 6, '2021-12-22 20:19:35', '2021-12-23 11:24:31');
INSERT INTO `tb_shop_type` VALUES (7, '亲子游乐', '/types/qzyl.png', 7, '2021-12-22 20:19:53', '2021-12-23 11:24:31');
INSERT INTO `tb_shop_type` VALUES (8, '酒吧', '/types/jiuba.png', 8, '2021-12-22 20:20:02', '2021-12-23 11:24:31');
INSERT INTO `tb_shop_type` VALUES (9, '轰趴馆', '/types/hpg.png', 9, '2021-12-22 20:20:08', '2021-12-23 11:24:31');
INSERT INTO `tb_shop_type` VALUES (10, '美睫·美甲', '/types/mjmj.png', 4, '2021-12-22 20:21:46', '2021-12-23 11:24:31');

-- ----------------------------
-- Table structure for tb_sign
-- ----------------------------
DROP TABLE IF EXISTS `tb_sign`;
CREATE TABLE `tb_sign`  (
  `id` bigint(20) UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint(20) UNSIGNED NOT NULL COMMENT '用户id',
  `year` year NOT NULL COMMENT '签到的年',
  `month` tinyint(2) NOT NULL COMMENT '签到的月',
  `date` date NOT NULL COMMENT '签到的日期',
  `is_backup` tinyint(1) UNSIGNED NULL DEFAULT NULL COMMENT '是否补签',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci ROW_FORMAT = Compact;

-- tb_sign 初始数据

-- ----------------------------
-- Table structure for tb_user
-- ----------------------------
DROP TABLE IF EXISTS `tb_user`;
-- 邮箱是唯一登录标识，动态行格式支持完整邮箱唯一索引。
CREATE TABLE `tb_user`  (
  `id` bigint(20) UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `email` varchar(255) NOT NULL COMMENT '邮箱地址',
  `password` varchar(128) NULL COMMENT 'BCrypt 密码摘要，未设置时为空',
  `nick_name` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '昵称，默认是用户id',
  `icon` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '人物头像',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_user_email` (`email`)
) ENGINE = InnoDB AUTO_INCREMENT = 1010 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci ROW_FORMAT = Dynamic;

-- tb_user 初始数据
INSERT INTO `tb_user` (`id`, `email`, `nick_name`, `icon`, `create_time`, `update_time`) VALUES (1, 'user1@example.com', '小鱼同学', '/imgs/blogs/blog1.jpg', '2021-12-24 10:27:19', '2022-01-11 16:04:00');
INSERT INTO `tb_user` (`id`, `email`, `nick_name`, `icon`, `create_time`, `update_time`) VALUES (2, 'user2@example.com', '可可今天不吃肉', '/imgs/icons/kkjtbcr.jpg', '2021-12-24 15:14:39', '2021-12-28 19:58:04');
INSERT INTO `tb_user` (`id`, `email`, `nick_name`, `icon`, `create_time`, `update_time`) VALUES (4, 'user4@example.com', 'user_slxaxy2au9f3tanffaxr', '', '2022-01-07 12:07:53', '2022-01-07 12:07:53');
INSERT INTO `tb_user` (`id`, `email`, `nick_name`, `icon`, `create_time`, `update_time`) VALUES (5, 'user5@example.com', '可爱多', '/imgs/icons/user5-icon.png', '2022-01-07 16:11:33', '2022-03-11 09:09:20');
INSERT INTO `tb_user` (`id`, `email`, `nick_name`, `icon`, `create_time`, `update_time`) VALUES (6, 'user6@example.com', 'user_xn5wr3hpsv', '', '2022-02-07 17:54:10', '2022-02-07 17:54:10');

-- ----------------------------
-- Table structure for tb_user_info
-- ----------------------------
DROP TABLE IF EXISTS `tb_user_info`;
CREATE TABLE `tb_user_info`  (
  `user_id` bigint(20) UNSIGNED NOT NULL COMMENT '主键，用户id',
  `city` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '城市名称',
  `introduce` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '个人介绍，不要超过128个字符',
  `fans` int(8) UNSIGNED NULL DEFAULT 0 COMMENT '粉丝数量',
  `followee` int(8) UNSIGNED NULL DEFAULT 0 COMMENT '关注的人的数量',
  `gender` tinyint(1) UNSIGNED NULL DEFAULT 0 COMMENT '性别，0：男，1：女',
  `birthday` date NULL DEFAULT NULL COMMENT '生日',
  `credits` int(8) UNSIGNED NULL DEFAULT 0 COMMENT '积分',
  `level` tinyint(1) UNSIGNED NULL DEFAULT 0 COMMENT '会员级别，0~9级,0代表未开通会员',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`user_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci ROW_FORMAT = Compact;

-- tb_user_info 初始数据

-- ----------------------------
-- Table structure for tb_voucher
-- ----------------------------
DROP TABLE IF EXISTS `tb_voucher`;
CREATE TABLE `tb_voucher`  (
  `id` bigint(20) UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `shop_id` bigint(20) UNSIGNED NULL DEFAULT NULL COMMENT '商铺id',
  `title` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '代金券标题',
  `sub_title` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '副标题',
  `rules` varchar(1024) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '使用规则',
  `pay_value` bigint(10) UNSIGNED NOT NULL COMMENT '支付金额，单位是分。例如200代表2元',
  `actual_value` bigint(10) NOT NULL COMMENT '抵扣金额，单位是分。例如200代表2元',
  `type` tinyint(1) UNSIGNED NOT NULL DEFAULT 0 COMMENT '0,普通券；1,秒杀券',
  `status` tinyint(1) UNSIGNED NOT NULL DEFAULT 1 COMMENT '1,上架; 2,下架; 3,过期',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 10 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci ROW_FORMAT = Compact;

-- tb_voucher 初始数据
INSERT INTO `tb_voucher` VALUES (1, 1, '50元代金券', '周一至周日均可使用', '全场通用\\n无需预约\\n可无限叠加\\不兑现、不找零\\n仅限堂食', 4750, 5000, 0, 1, '2022-01-04 09:42:39', '2022-01-04 09:43:31');

-- ----------------------------
-- Table structure for tb_voucher_order
-- ----------------------------
DROP TABLE IF EXISTS `tb_voucher_order`;
CREATE TABLE `tb_voucher_order`  (
  `id` bigint(20) NOT NULL COMMENT '主键',
  `user_id` bigint(20) UNSIGNED NOT NULL COMMENT '下单的用户id',
  `voucher_id` bigint(20) UNSIGNED NOT NULL COMMENT '购买的代金券id',
  `pay_type` tinyint(1) UNSIGNED NOT NULL DEFAULT 1 COMMENT '支付方式 1：余额支付；2：支付宝；3：微信',
  `status` tinyint(1) UNSIGNED NOT NULL DEFAULT 1 COMMENT '订单状态，1：未支付；2：已支付；3：已核销；4：已取消；5：退款中；6：已退款',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '下单时间',
  `pay_time` timestamp NULL DEFAULT NULL COMMENT '支付时间',
  `use_time` timestamp NULL DEFAULT NULL COMMENT '核销时间',
  `refund_time` timestamp NULL DEFAULT NULL COMMENT '退款时间',
  `update_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  -- 同一用户每张券限购一次，个人订单按订单号倒序查询。
  UNIQUE KEY uk_user_voucher (user_id, voucher_id),
  KEY idx_user_order (user_id, id),
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci ROW_FORMAT = Compact;

-- tb_voucher_order 初始数据

SET FOREIGN_KEY_CHECKS = 1;
