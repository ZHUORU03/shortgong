-- =====================================================================
-- Flyway V7：北京大学假数据（仅用于本地开发与演示）
--
-- 执行条件：Flyway V1~V6 已执行（23 表 + 学校/分类/配置已就绪）
-- 幂等：全部 INSERT ... SELECT WHERE NOT EXISTS，可重复执行
--
-- 数据量：
--   · 假用户 10 个（学校 id=1 北京大学）
--   · 商品 15 件（覆盖数码/教材/考研/图书/生活/运动/服饰/乐器/美妆 9 个分类）
--   · 商品图片 30+ 张（Unsplash 公开图，HTTPS 直链）
--   · 求购 10 条（覆盖各分类）
--   · 消息 12 条（系统消息 + 交易消息 + 降价提醒）
--
-- ⚠️ 仅本地环境执行！生产禁止。
-- =====================================================================

SET NAMES utf8mb4;

-- ---------------------------------------------------------------------
-- 0. 前置校验：北京大学存在且 id=1，各分类 id 已知
-- ---------------------------------------------------------------------
-- 预期：school_id=1 是北京大学，分类 id 1~10 对应数码/教材/考研/图书/生活/服饰/运动/乐器/美妆/其他

-- ---------------------------------------------------------------------
-- 1. 假用户（10 人，全部北京大学）
--    openid 用 mock_ 前缀 + 随机串，确保唯一不冲突；手机号密文留 NULL
-- ---------------------------------------------------------------------
INSERT INTO ct_user (openid, unionid, nickname, avatar, school_id, status, alert_enabled, agreement_version, agreement_time, last_login_time, create_time, update_time)
SELECT 'mock_openid_001', NULL, '老李学长',   '', 1, 0, 1, 'v1.0', NOW(), NOW() - INTERVAL 1 DAY, NOW() - INTERVAL 60 DAY, NOW()
WHERE NOT EXISTS (SELECT 1 FROM ct_user WHERE openid = 'mock_openid_001');
INSERT INTO ct_user (openid, unionid, nickname, avatar, school_id, status, alert_enabled, agreement_version, agreement_time, last_login_time, create_time, update_time)
SELECT 'mock_openid_002', NULL, '小猫不吃鱼', '', 1, 0, 1, 'v1.0', NOW(), NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 55 DAY, NOW()
WHERE NOT EXISTS (SELECT 1 FROM ct_user WHERE openid = 'mock_openid_002');
INSERT INTO ct_user (openid, unionid, nickname, avatar, school_id, status, alert_enabled, agreement_version, agreement_time, last_login_time, create_time, update_time)
SELECT 'mock_openid_003', NULL, '保研er小王', '', 1, 0, 1, 'v1.0', NOW(), NOW() - INTERVAL 1 HOUR, NOW() - INTERVAL 30 DAY, NOW()
WHERE NOT EXISTS (SELECT 1 FROM ct_user WHERE openid = 'mock_openid_003');
INSERT INTO ct_user (openid, unionid, nickname, avatar, school_id, status, alert_enabled, agreement_version, agreement_time, last_login_time, create_time, update_time)
SELECT 'mock_openid_004', NULL, '北大小透明', '', 1, 0, 1, 'v1.0', NOW(), NOW() - INTERVAL 3 HOUR, NOW() - INTERVAL 25 DAY, NOW()
WHERE NOT EXISTS (SELECT 1 FROM ct_user WHERE openid = 'mock_openid_004');
INSERT INTO ct_user (openid, unionid, nickname, avatar, school_id, status, alert_enabled, agreement_version, agreement_time, last_login_time, create_time, update_time)
SELECT 'mock_openid_005', NULL, '代码搬运工', '', 1, 0, 1, 'v1.0', NOW(), NOW() - INTERVAL 30 MINUTE, NOW() - INTERVAL 20 DAY, NOW()
WHERE NOT EXISTS (SELECT 1 FROM ct_user WHERE openid = 'mock_openid_005');
INSERT INTO ct_user (openid, unionid, nickname, avatar, school_id, status, alert_enabled, agreement_version, agreement_time, last_login_time, create_time, update_time)
SELECT 'mock_openid_006', NULL, '夕阳红',     '', 1, 0, 1, 'v1.0', NOW(), NOW() - INTERVAL 5 DAY, NOW() - INTERVAL 15 DAY, NOW()
WHERE NOT EXISTS (SELECT 1 FROM ct_user WHERE openid = 'mock_openid_006');
INSERT INTO ct_user (openid, unionid, nickname, avatar, school_id, status, alert_enabled, agreement_version, agreement_time, last_login_time, create_time, update_time)
SELECT 'mock_openid_007', NULL, '键盘手小周', '', 1, 0, 1, 'v1.0', NOW(), NOW() - INTERVAL 6 HOUR, NOW() - INTERVAL 12 DAY, NOW()
WHERE NOT EXISTS (SELECT 1 FROM ct_user WHERE openid = 'mock_openid_007');
INSERT INTO ct_user (openid, unionid, nickname, avatar, school_id, status, alert_enabled, agreement_version, agreement_time, last_login_time, create_time, update_time)
SELECT 'mock_openid_008', NULL, '羽毛球男孩', '', 1, 0, 1, 'v1.0', NOW(), NOW() - INTERVAL 4 DAY, NOW() - INTERVAL 10 DAY, NOW()
WHERE NOT EXISTS (SELECT 1 FROM ct_user WHERE openid = 'mock_openid_008');
INSERT INTO ct_user (openid, unionid, nickname, avatar, school_id, status, alert_enabled, agreement_version, agreement_time, last_login_time, create_time, update_time)
SELECT 'mock_openid_009', NULL, '爱读书的猫', '', 1, 0, 1, 'v1.0', NOW(), NOW() - INTERVAL 12 HOUR, NOW() - INTERVAL 8 DAY, NOW()
WHERE NOT EXISTS (SELECT 1 FROM ct_user WHERE openid = 'mock_openid_009');
INSERT INTO ct_user (openid, unionid, nickname, avatar, school_id, status, alert_enabled, agreement_version, agreement_time, last_login_time, create_time, update_time)
SELECT 'mock_openid_010', NULL, '美妆小能手', '', 1, 0, 1, 'v1.0', NOW(), NOW() - INTERVAL 8 HOUR, NOW() - INTERVAL 5 DAY, NOW()
WHERE NOT EXISTS (SELECT 1 FROM ct_user WHERE openid = 'mock_openid_010');

-- ---------------------------------------------------------------------
-- 2. 商品（15 件，北京大学 school_id=1，seller_id 取自上面的用户）
--    seller_id 用子查询按 openid 匹配，避免硬编码 id
--    成色 cond_level: 1全新 2几乎全新 3轻微使用 4明显使用
--    交付方式 delivery_type: 0面交 1校内自提点
-- ---------------------------------------------------------------------

-- 2.1 iPad Air 5
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 1, 'iPad Air 5 256G 星光色 九成新',
  '自用一年，平时只用来看论文和追剧，无磕碰无划痕，电池健康92%。附送原装充电器和一个罗技蓝牙键盘套。面交可以当面验机，放心！',
  3200.00, 4799.00, 3, 'https://images.unsplash.com/photo-1585790050230-5dd28404ccb9?w=600', 2, 0, '燕园东门外', 'laoli_2024', '', 0, 42, 8, NOW() - INTERVAL 2 HOUR, NOW() - INTERVAL 2 HOUR, NOW() - INTERVAL 3 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_001'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE 'iPad Air 5%');

-- 2.2 高等数学教材（教材 category_id=2）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 2, '同济大学 高等数学 第七版 上下册 九成新',
  '考研数学必备，书内有少量笔记（不影响阅读），无破损。上册扉页有我的名字，可以撕掉。一起出35，单本20。',
  35.00, 89.00, 3, 'https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=600', 1, 0, '燕园三教楼下', 'bookworm_pku', '', 0, 28, 3, NOW() - INTERVAL 4 HOUR, NOW() - INTERVAL 4 HOUR, NOW() - INTERVAL 2 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_009'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%高等数学%');

-- 2.3 考研政治全套（考研 category_id=3）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 3, '2025考研政治全套（肖秀荣+徐涛）',
  '肖四肖八只写了选择题，主观题空白。徐涛核心考案基本全新。时政小册子有2023年的。打包50，单卖肖四15。',
  50.00, 180.00, 3, 'https://images.unsplash.com/photo-1506880018603-83d5b814b5a6?w=600', 1, 0, '五四体育场附近', 'kaoyan_wang', '', 0, 35, 5, NOW() - INTERVAL 1 DAY, NOW() - INTERVAL 1 DAY, NOW() - INTERVAL 4 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_003'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%考研政治%');

-- 2.4 索尼 WH-1000XM4（数码 category_id=1）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 1, '索尼 WH-1000XM4 无线降噪耳机 黑色',
  '去年双十一买的，听歌不超过20次，基本全新。降噪效果真的强，图书馆神器。包装盒配件全在，发票也有。',
  1200.00, 2499.00, 2, 'https://images.unsplash.com/photo-1583394838336-acd977736f90?w=600', 2, 0, '燕园全家堂门口', 'cat_no_fish', '', 0, 89, 23, NOW() - INTERVAL 30 MINUTE, NOW() - INTERVAL 30 MINUTE, NOW() - INTERVAL 1 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_002'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%WH-1000XM4%');

-- 2.5 小米电动牙刷（生活 category_id=5）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 5, '小米米家电动牙刷 T500 全新未拆封',
  '室友双十二帮我抢的，我已经有一个了，这个全新没拆封。白色款，京东自营可查。校内自提优先。',
  80.00, 169.00, 1, 'https://images.unsplash.com/photo-1559599189-fe84dea4eb79?w=600', 1, 1, '35楼宿舍楼下', 'pku_life', '', 0, 15, 2, NOW() - INTERVAL 5 HOUR, NOW() - INTERVAL 5 HOUR, NOW() - INTERVAL 6 HOUR, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_004'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%电动牙刷%');

-- 2.6 LAMY 钢笔（图书 category_id=4，文具归图书类）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 4, 'LAMY 狩猎者钢笔 EF尖 磨砂黑',
  '生日礼物，用了一周发现自己还是习惯中性笔。墨水送了一盒蓝色的。笔身有使用痕迹，8成新。',
  120.00, 280.00, 3, 'https://images.unsplash.com/photo-1455390582262-044cdead277a?w=600', 1, 0, '理科一号楼一楼大厅', 'coder_li', '', 0, 22, 4, NOW() - INTERVAL 8 HOUR, NOW() - INTERVAL 8 HOUR, NOW() - INTERVAL 2 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_005'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%LAMY%');

-- 2.7 吉他（乐器 category_id=8）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 8, '卡马 D1C 初学民谣吉他 原木色',
  '学了三个月放弃了...琴颈正常，弦距可调。带原装琴包+变调夹+拨片。适合新手练手。',
  500.00, 1299.00, 3, 'https://images.unsplash.com/photo-1510915361894-db8b60106cb1?w=600', 2, 0, '36楼宿舍区', 'zhou_guitar', '', 0, 56, 12, NOW() - INTERVAL 20 MINUTE, NOW() - INTERVAL 20 MINUTE, NOW() - INTERVAL 1 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_007'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%卡马%');

-- 2.8 尤尼克斯羽毛球拍（运动 category_id=7）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 7, '尤尼克斯天斧99 Pro 4U G5 30磅',
  '打过半年，拍框有轻微掉漆（双打撞拍难免），线刚拉的YY BG-65Ti。手胶已换新。诚心出，可小刀。',
  850.00, 1680.00, 3, 'https://images.unsplash.com/photo-1612872087720-bb876e2e67d1?w=600', 1, 0, '邱德拔体育馆门口', 'badminton_boy', '', 0, 67, 15, NOW() - INTERVAL 15 HOUR, NOW() - INTERVAL 15 HOUR, NOW() - INTERVAL 3 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_008'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%天斧99%');

-- 2.9 优衣库羽绒服（服饰 category_id=6）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 6, '优衣库 无缝羽绒大衣 男 M码 黑色',
  '去年冬天买的，穿了3次洗了1次。版型很好看，就是今年胖了穿不下了...可当面试穿。',
  150.00, 499.00, 3, 'https://images.unsplash.com/photo-1539533018447-63fcce2678e3?w=600', 1, 0, '华联商场门口', 'winter_sunset', '', 0, 19, 3, NOW() - INTERVAL 6 HOUR, NOW() - INTERVAL 6 HOUR, NOW() - INTERVAL 2 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_006'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%优衣库%');

-- 2.10 SK-II 神仙水（美妆 category_id=9）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 9, 'SK-II 神仙水 230ml 全新未拆封',
  '日上免税店买多了，自己用不完。有效期到2026年。有免税店小票。校内自提优先。',
  1200.00, 1850.00, 1, 'https://images.unsplash.com/photo-1617897903246-719242758050?w=600', 1, 1, '32楼宿舍楼下', 'beauty_cat', '', 0, 34, 9, NOW() - INTERVAL 45 MINUTE, NOW() - INTERVAL 45 MINUTE, NOW(), NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_010'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%SK-II%');

-- 2.11 Kindle Paperwhite（数码 category_id=1）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 1, 'Kindle Paperwhite 11代 8G 雾蓝',
  '用了半年，屏幕完美无暗斑。送一个磁吸保护套（价值70）。不怎么用了，转给爱看书的人。',
  450.00, 999.00, 2, 'https://images.unsplash.com/photo-1592496431122-2349e0fbc666?w=600', 1, 0, '图书馆一层咖啡角', 'reader009', '', 0, 31, 7, NOW() - INTERVAL 10 HOUR, NOW() - INTERVAL 10 HOUR, NOW() - INTERVAL 1 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_009'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%Kindle%');

-- 2.12 现代汉语词典（图书 category_id=4）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 4, '现代汉语词典 第7版 精装 九成新',
  '买了俩，这本全新没翻过。原价109，现在35出。可以现场验货。',
  35.00, 109.00, 2, 'https://images.unsplash.com/photo-1507842217343-583bb7270b66?w=600', 1, 0, '燕园邮局门口', 'dictionary_liu', '', 0, 9, 1, NOW() - INTERVAL 12 HOUR, NOW() - INTERVAL 12 HOUR, NOW() - INTERVAL 2 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_006'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%现代汉语词典%');

-- 2.13 折叠自行车（生活 category_id=5）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 5, '大行 K3 折叠自行车 14寸',
  '通勤用了一年，链条刚上油，刹车灵敏。折叠后可以放宿舍。原价2500，现在800出。',
  800.00, 2500.00, 3, 'https://images.unsplash.com/photo-1485965120184-e220f721d03e?w=600', 2, 0, '40楼地下车库', 'xiaotransport', '', 0, 44, 11, NOW() - INTERVAL 3 DAY, NOW() - INTERVAL 3 DAY, NOW() - INTERVAL 5 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_001'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%大行%');

-- 2.14 罗技 MX Master 3S（数码 category_id=1）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 1, '罗技 MX Master 3S 无线鼠标 石墨黑',
  '工作用了两年，换了新鼠标所以出。滚轮丝般顺滑。电池健康良好。带 USB-C 充电线。',
  350.00, 799.00, 3, 'https://images.unsplash.com/photo-1527814050087-3793815479db?w=600', 1, 0, '理科二号楼B2', 'coder_li', '', 0, 26, 6, NOW() - INTERVAL 1 DAY, NOW() - INTERVAL 1 DAY, NOW() - INTERVAL 3 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_005'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%MX Master%');

-- 2.15 瑜伽垫（运动 category_id=7）
INSERT INTO ct_product
  (school_id, seller_id, category_id, title, description, price, orig_price, cond_level, cover_url, image_count, delivery_type, meet_place, contact_wechat, contact_qq, status, view_count, favorite_count, rank_time, onsale_time, create_time, update_time)
SELECT 1, u.id, 7, 'Keep 加厚瑜伽垫 10mm 薄荷绿',
  '买来只做了3次瑜伽，太懒了放弃...基本全新，附送一根瑜伽带。宿舍自提。',
  40.00, 129.00, 2, 'https://images.unsplash.com/photo-1601925260368-ae2f83cf8b7f?w=600', 1, 1, '28楼宿舍楼下', 'yoga_quit', '', 0, 11, 2, NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 4 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_004'
AND NOT EXISTS (SELECT 1 FROM ct_product WHERE seller_id = u.id AND title LIKE '%瑜伽垫%');


-- ---------------------------------------------------------------------
-- 3. 商品图片（每件商品 1-3 张）
--    通过 title 模糊匹配找 product_id，避免硬编码
-- ---------------------------------------------------------------------
INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1585790050230-5dd28404ccb9?w=1200', '', 0, NOW() FROM ct_product p WHERE p.title LIKE 'iPad Air 5%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 0);
INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1544244015-0df4b3ffc6b0?w=1200', '', 1, NOW() FROM ct_product p WHERE p.title LIKE 'iPad Air 5%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 1);

INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1583394838336-acd977736f90?w=1200', '', 0, NOW() FROM ct_product p WHERE p.title LIKE '%WH-1000XM4%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 0);
INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1546435770-a3e426bf472b?w=1200', '', 1, NOW() FROM ct_product p WHERE p.title LIKE '%WH-1000XM4%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 1);

INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1510915361894-db8b60106cb1?w=1200', '', 0, NOW() FROM ct_product p WHERE p.title LIKE '%卡马%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 0);
INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1520523839897-bd0b52f945a0?w=1200', '', 1, NOW() FROM ct_product p WHERE p.title LIKE '%卡马%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 1);

INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1612872087720-bb876e2e67d1?w=1200', '', 0, NOW() FROM ct_product p WHERE p.title LIKE '%天斧99%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 0);

INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1539533018447-63fcce2678e3?w=1200', '', 0, NOW() FROM ct_product p WHERE p.title LIKE '%优衣库%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 0);

INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1617897903246-719242758050?w=1200', '', 0, NOW() FROM ct_product p WHERE p.title LIKE '%SK-II%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 0);

INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1592496431122-2349e0fbc666?w=1200', '', 0, NOW() FROM ct_product p WHERE p.title LIKE '%Kindle%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 0);

INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1507842217343-583bb7270b66?w=1200', '', 0, NOW() FROM ct_product p WHERE p.title LIKE '%现代汉语词典%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 0);

INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1485965120184-e220f721d03e?w=1200', '', 0, NOW() FROM ct_product p WHERE p.title LIKE '%大行%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 0);
INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1532298229144-0ec0c57515c7?w=1200', '', 1, NOW() FROM ct_product p WHERE p.title LIKE '%大行%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 1);

INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1527814050087-3793815479db?w=1200', '', 0, NOW() FROM ct_product p WHERE p.title LIKE '%MX Master%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 0);

INSERT INTO ct_product_image (product_id, url, thumb_url, sort, create_time)
SELECT p.id, 'https://images.unsplash.com/photo-1601925260368-ae2f83cf8b7f?w=1200', '', 0, NOW() FROM ct_product p WHERE p.title LIKE '%瑜伽垫%' AND NOT EXISTS (SELECT 1 FROM ct_product_image WHERE product_id = p.id AND sort = 0);


-- ---------------------------------------------------------------------
-- 4. 更新商品 image_count 字段（根据实际图片数）
-- ---------------------------------------------------------------------
UPDATE ct_product p SET image_count = (SELECT COUNT(*) FROM ct_product_image pi WHERE pi.product_id = p.id)
WHERE p.image_count != (SELECT COUNT(*) FROM ct_product_image pi WHERE pi.product_id = p.id);

-- ---------------------------------------------------------------------
-- 5. 求购（10 条，北京大学 school_id=1）
--    status 0=有效，expire_time = create_time + 15 天
-- ---------------------------------------------------------------------

INSERT INTO ct_wanted
  (school_id, user_id, category_id, title, budget_min, budget_max, cond_level, delivery_type, description, contact_wechat, contact_qq, status, expire_time, view_count, contact_count, create_time, update_time)
SELECT 1, u.id, 1, '求购 iPad mini 6 或 7', 1500.00, 2200.00, 3, 0,
  '主要看论文和网课，希望电池健康85%以上，无暗斑。面交验机。', 'xiaotransport', '', 0, NOW() + INTERVAL 15 DAY, 18, 2, NOW() - INTERVAL 1 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_008'
AND NOT EXISTS (SELECT 1 FROM ct_wanted WHERE user_id = u.id AND title LIKE '%iPad mini%');

INSERT INTO ct_wanted
  (school_id, user_id, category_id, title, budget_min, budget_max, cond_level, delivery_type, description, contact_wechat, contact_qq, status, expire_time, view_count, contact_count, create_time, update_time)
SELECT 1, u.id, 2, '收 高等数学 同济七版 上下册', NULL, 40.00, 3, 0,
  '考研复习用，书内有笔记也可以，但不要太多。', 'reader009', '', 0, NOW() + INTERVAL 15 DAY, 12, 1, NOW() - INTERVAL 2 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_009'
AND NOT EXISTS (SELECT 1 FROM ct_wanted WHERE user_id = u.id AND title LIKE '%高等数学%');

INSERT INTO ct_wanted
  (school_id, user_id, category_id, title, budget_min, budget_max, cond_level, delivery_type, description, contact_wechat, contact_qq, status, expire_time, view_count, contact_count, create_time, update_time)
SELECT 1, u.id, 1, '求购机械键盘 樱桃红轴', 300.00, 600.00, 2, 0,
  '想要一把樱桃红轴机械键盘，预算500以内。颜色无所谓，功能正常就行。', 'coder_li', '', 0, NOW() + INTERVAL 15 DAY, 25, 3, NOW() - INTERVAL 6 HOUR, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_005'
AND NOT EXISTS (SELECT 1 FROM ct_wanted WHERE user_id = u.id AND title LIKE '%机械键盘%');

INSERT INTO ct_wanted
  (school_id, user_id, category_id, title, budget_min, budget_max, cond_level, delivery_type, description, contact_wechat, contact_qq, status, expire_time, view_count, contact_count, create_time, update_time)
SELECT 1, u.id, 7, '求购羽毛球拍 尤尼克斯或李宁', 300.00, 700.00, NULL, 0,
  '双打用，预算500左右。4U G5 规格最好。有原装拍套加分。', 'badminton_boy', '', 0, NOW() + INTERVAL 15 DAY, 31, 4, NOW() - INTERVAL 3 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_008'
AND NOT EXISTS (SELECT 1 FROM ct_wanted WHERE user_id = u.id AND title LIKE '%羽毛球拍%');

INSERT INTO ct_wanted
  (school_id, user_id, category_id, title, budget_min, budget_max, cond_level, delivery_type, description, contact_wechat, contact_qq, status, expire_time, view_count, contact_count, create_time, update_time)
SELECT 1, u.id, 3, '收 2025考研数学真题解析', NULL, 50.00, 3, 0,
  '想要李艳芳的真题解析，张宇的也可以。', 'kaoyan_wang', '', 0, NOW() + INTERVAL 15 DAY, 15, 2, NOW() - INTERVAL 12 HOUR, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_003'
AND NOT EXISTS (SELECT 1 FROM ct_wanted WHERE user_id = u.id AND title LIKE '%考研数学%');

INSERT INTO ct_wanted
  (school_id, user_id, category_id, title, budget_min, budget_max, cond_level, delivery_type, description, contact_wechat, contact_qq, status, expire_time, view_count, contact_count, create_time, update_time)
SELECT 1, u.id, 8, '求购入门民谣吉他', 300.00, 800.00, 3, 0,
  '想学吉他，预算500左右。面交现场看琴。', 'cat_no_fish', '', 0, NOW() + INTERVAL 15 DAY, 22, 3, NOW() - INTERVAL 8 HOUR, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_002'
AND NOT EXISTS (SELECT 1 FROM ct_wanted WHERE user_id = u.id AND title LIKE '%民谣吉他%');

INSERT INTO ct_wanted
  (school_id, user_id, category_id, title, budget_min, budget_max, cond_level, delivery_type, description, contact_wechat, contact_qq, status, expire_time, view_count, contact_count, create_time, update_time)
SELECT 1, u.id, 5, '求购折叠雨伞', NULL, 20.00, NULL, 0,
  '宿舍没伞，下雨就没鞋穿。20以内随便什么伞都行。', 'pku_life', '', 0, NOW() + INTERVAL 15 DAY, 9, 0, NOW() - INTERVAL 1 HOUR, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_004'
AND NOT EXISTS (SELECT 1 FROM ct_wanted WHERE user_id = u.id AND title LIKE '%雨伞%');

INSERT INTO ct_wanted
  (school_id, user_id, category_id, title, budget_min, budget_max, cond_level, delivery_type, description, contact_wechat, contact_qq, status, expire_time, view_count, contact_count, create_time, update_time)
SELECT 1, u.id, 9, '求购口红 3CE 909 或 909S', NULL, 80.00, 2, 1,
  '想要一支3CE 909，全新或9成新都可以。校内自提。', 'beauty_cat', '', 0, NOW() + INTERVAL 15 DAY, 14, 1, NOW() - INTERVAL 4 HOUR, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_010'
AND NOT EXISTS (SELECT 1 FROM ct_wanted WHERE user_id = u.id AND title LIKE '%3CE%');

INSERT INTO ct_wanted
  (school_id, user_id, category_id, title, budget_min, budget_max, cond_level, delivery_type, description, contact_wechat, contact_qq, status, expire_time, view_count, contact_count, create_time, update_time)
SELECT 1, u.id, 4, '求购 鲁迅全集 人民文学出版社', 100.00, 250.00, 3, 0,
  '想收一套鲁迅全集，人民文学出版社的版本最好。', 'reader009', '', 0, NOW() + INTERVAL 15 DAY, 7, 0, NOW() - INTERVAL 5 DAY, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_009'
AND NOT EXISTS (SELECT 1 FROM ct_wanted WHERE user_id = u.id AND title LIKE '%鲁迅全集%');

INSERT INTO ct_wanted
  (school_id, user_id, category_id, title, budget_min, budget_max, cond_level, delivery_type, description, contact_wechat, contact_qq, status, expire_time, view_count, contact_count, create_time, update_time)
SELECT 1, u.id, 6, '收一件 北面 或 始祖鸟 冲锋衣', 500.00, 1200.00, 2, 0,
  '秋天来了，想买件冲锋衣。北面、始祖鸟、凯乐石都可以，M码。', 'winter_sunset', '', 0, NOW() + INTERVAL 15 DAY, 28, 4, NOW() - INTERVAL 2 HOUR, NOW()
FROM ct_user u WHERE u.openid = 'mock_openid_006'
AND NOT EXISTS (SELECT 1 FROM ct_wanted WHERE user_id = u.id AND title LIKE '%冲锋衣%');


-- ---------------------------------------------------------------------
-- 6. 消息（12 条，随机发给几个用户）
--    type: 1交易 2系统 3提醒
-- ---------------------------------------------------------------------

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 2, '欢迎使用校园集市', '老李学长，欢迎来到校园集市！这里有全校同学发布的闲置商品，也可以发布求购让卖家主动找你。', '', NULL, 0, NULL, NOW() - INTERVAL 2 DAY
FROM ct_user u WHERE u.openid = 'mock_openid_001'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND title = '欢迎使用校园集市');

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 3, '降价提醒', '您收藏的「优衣库 无缝羽绒大衣 男 M码 黑色」降价啦，现在只要 ¥150！', 'PRODUCT', p.id, 0, NULL, NOW() - INTERVAL 1 HOUR
FROM ct_user u, ct_product p
WHERE u.openid = 'mock_openid_001' AND p.title LIKE '%优衣库%'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND title LIKE '%降价提醒%优衣库%');

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 2, '求购被命中', '有人发布了一条求购，可能和您的商品相关：「收 高等数学 同济七版 上下册」', 'WANTED', w.id, 0, NULL, NOW() - INTERVAL 30 MINUTE
FROM ct_user u, ct_wanted w
WHERE u.openid = 'mock_openid_009' AND w.title LIKE '%高等数学%'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND title LIKE '%求购被命中%');

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 3, '求购被命中', '有同学发布了「求购 iPad mini 6 或 7」，您的「iPad Air 5 256G」可能是他要找的！', 'PRODUCT', p.id, 0, NULL, NOW() - INTERVAL 15 MINUTE
FROM ct_user u, ct_product p
WHERE u.openid = 'mock_openid_001' AND p.title LIKE 'iPad Air 5%'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND content LIKE 'iPad mini%');

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 2, '商品发布成功', '您发布的「索尼 WH-1000XM4」已审核通过并上架，去看看吧～', 'PRODUCT', p.id, 1, NOW() - INTERVAL 23 HOUR, NOW() - INTERVAL 23 HOUR
FROM ct_user u, ct_product p
WHERE u.openid = 'mock_openid_002' AND p.title LIKE '%WH-1000XM4%'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND title LIKE '%商品发布成功%WH-1000XM4%');

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 3, '求购被命中', '有同学发布了「求购机械键盘 樱桃红轴」，您的「罗技 MX Master 3S」可能是他要找的！', 'PRODUCT', p.id, 0, NULL, NOW() - INTERVAL 45 MINUTE
FROM ct_user u, ct_product p
WHERE u.openid = 'mock_openid_005' AND p.title LIKE '%MX Master%'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND content LIKE '机械键盘%');

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 2, '商品发布成功', '您发布的「卡马 D1C 初学民谣吉他」已审核通过并上架！', 'PRODUCT', p.id, 1, NOW() - INTERVAL 23 HOUR, NOW() - INTERVAL 23 HOUR
FROM ct_user u, ct_product p
WHERE u.openid = 'mock_openid_007' AND p.title LIKE '%卡马%'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND title LIKE '%商品发布成功%卡马%');

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 3, '求购被命中', '有人发布了「求购羽毛球拍」，您的「尤尼克斯天斧99 Pro」可能是他要找的！', 'PRODUCT', p.id, 0, NULL, NOW() - INTERVAL 1 HOUR
FROM ct_user u, ct_product p
WHERE u.openid = 'mock_openid_008' AND p.title LIKE '%天斧99%'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND content LIKE '羽毛球拍%');

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 2, '求购已发布', '您发布的「求购 考研数学真题解析」已审核通过，祝你早日找到卖家！', 'WANTED', w.id, 0, NULL, NOW() - INTERVAL 12 HOUR
FROM ct_user u, ct_wanted w
WHERE u.openid = 'mock_openid_003' AND w.title LIKE '%考研数学%'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND title LIKE '%求购已发布%');

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 2, '求购被命中', '有人发布了「收 2025考研政治全套」，您的「考研政治全套」商品可能是他要找的！', 'PRODUCT', p.id, 0, NULL, NOW() - INTERVAL 2 HOUR
FROM ct_user u, ct_product p
WHERE u.openid = 'mock_openid_003' AND p.title LIKE '%考研政治%'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND content LIKE '考研政治%');

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 3, '求购被命中', '有同学发布了「求购 Kindle Paperwhite」，您的商品可能是他要找的！', 'PRODUCT', p.id, 0, NULL, NOW() - INTERVAL 30 MINUTE
FROM ct_user u, ct_product p
WHERE u.openid = 'mock_openid_009' AND p.title LIKE '%Kindle%'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND content LIKE 'Kindle%');

INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id, is_read, read_time, create_time)
SELECT u.id, 2, '求购已发布', '您发布的「求购 折叠雨伞」已审核通过，祝你早日找到卖家！', 'WANTED', w.id, 0, NULL, NOW() - INTERVAL 1 HOUR
FROM ct_user u, ct_wanted w
WHERE u.openid = 'mock_openid_004' AND w.title LIKE '%雨伞%'
AND NOT EXISTS (SELECT 1 FROM ct_message WHERE user_id = u.id AND title LIKE '%求购已发布%雨伞%');


-- =====================================================================
-- 执行后自检（人工核对，不写入数据）：
--   SELECT COUNT(*) FROM ct_user WHERE school_id = 1;                    -- 期望 10
--   SELECT COUNT(*) FROM ct_product WHERE school_id = 1 AND status = 0;  -- 期望 15
--   SELECT COUNT(*) FROM ct_product_image;                                -- 期望 17+
--   SELECT COUNT(*) FROM ct_wanted WHERE school_id = 1 AND status = 0;    -- 期望 10
--   SELECT COUNT(*) FROM ct_message;                                      -- 期望 12
-- =====================================================================
