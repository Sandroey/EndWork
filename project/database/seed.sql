-- ============================================================
-- MPfor200 示例数据 (v2)
-- 密码统一为: 123456
-- ============================================================

USE mpfor200;

INSERT INTO users (account_id, username, email, password_hash, phone, bio, location, avatar_url) VALUES
('BW10001', 'Mori',  'mori@example.com',  '$2b$12$D6gl8gypr3U4noqYi9jHw.suIWwhmk4OH.GfenLrU0F/ZDaGnQBKK', '13800001001', '山间暮色收藏家', '南京', 'https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=160'),
('BW10002', 'North', 'north@example.com', '$2b$12$D6gl8gypr3U4noqYi9jHw.suIWwhmk4OH.GfenLrU0F/ZDaGnQBKK', '13800001002', '荒野与湖泊',     '杭州', 'https://images.unsplash.com/photo-1494790108377-be9c29b29330?w=160'),
('BW10003', 'Lumen', 'lumen@example.com','$2b$12$D6gl8gypr3U4noqYi9jHw.suIWwhmk4OH.GfenLrU0F/ZDaGnQBKK', '13800001003', '公路与日落',     '成都', 'https://images.unsplash.com/photo-1500648767791-00dcc994a43e?w=160');

INSERT INTO posts (user_id, num, image_url, thumbnail_url, location_name, latitude, longitude, description, ai_caption, aperture, shutter_speed, iso, focal_length, style, grad_r, grad_g, grad_b, sun_x, sun_y, view_count, ai_enhanced) VALUES
(1, 1, 'https://images.unsplash.com/photo-1519608487953-e999c86e7455?w=900', 'https://images.unsplash.com/photo-1519608487953-e999c86e7455?w=300', '紫金山', 32.0617, 118.8490, '山间傍晚，晚风穿过松林，云层被落日染成温柔橘色。', '光影交错间，定格这一刻的美好。', 'f/2.0', '1/125s', 100, '35mm', '通透自然', 58, 58, 58, 0.5, 0.3, 1420, 1),
(2, 1, 'https://images.unsplash.com/photo-1493246507139-91e8fad9978e?w=900', 'https://images.unsplash.com/photo-1493246507139-91e8fad9978e?w=300', '千岛湖', 29.6085, 119.0318, '无人的荒野湖泊，清晨水面平静如同镜面。', '用镜头记录生活的诗意。', 'f/4.0', '1/250s', 200, '24mm', '冷调胶片', 40, 48, 70, 0.4, 0.2, 2100, 1),
(3, 1, 'https://images.unsplash.com/photo-1500530855697-b586d89ba3ee?w=900', 'https://images.unsplash.com/photo-1500530855697-b586d89ba3ee?w=300', '川西公路', 30.0500, 101.4900, '日落公路随拍，余晖铺满整条路。', '每一帧，都是时光的注脚。', 'f/2.8', '1/60s', 400, '50mm', '暖调复古', 90, 60, 40, 0.6, 0.4, 980, 0),
(1, 2, 'https://images.unsplash.com/photo-1470071459604-3b5ec3a7fe05?w=900', 'https://images.unsplash.com/photo-1470071459604-3b5ec3a7fe05?w=300', '黄山', 30.1283, 118.1635, '云海翻涌，松树在雾中若隐若现。', '按下快门，让瞬间成为永恒。', 'f/5.6', '1/500s', 100, '70mm', '通透自然', 65, 65, 65, 0.3, 0.25, 760, 1),
(2, 2, 'https://images.unsplash.com/photo-1441974231531-c6227db76b6e?w=900', 'https://images.unsplash.com/photo-1441974231531-c6227db76b6e?w=300', '西双版纳', 22.0017, 100.7931, '热带雨林的清晨光线穿过树冠。', '黑白之间，藏着世界的万千色彩。', 'f/1.8', '1/160s', 320, '35mm', '清新绿调', 30, 70, 45, 0.5, 0.35, 1150, 1),
(3, 2, 'https://images.unsplash.com/photo-1506905925346-21bda4d32df4?w=900', 'https://images.unsplash.com/photo-1506905925346-21bda4d32df4?w=300', '青海湖', 36.8867, 100.1677, '高原湖泊，天空与水面连成一线。', '在青海湖，用镜头记录生活的诗意。', 'f/8.0', '1/1000s', 64, '24mm', '冷调胶片', 35, 50, 75, 0.45, 0.2, 1680, 0);

INSERT INTO comments (user_id, post_id, content) VALUES
(2, 1, '光影太美了！'), (3, 1, '构图很棒，学习了'),
(1, 2, '好想去这个地方'), (3, 2, '色调很舒服'),
(1, 3, '公路片的感觉'), (2, 4, '云海太震撼了');

INSERT INTO likes (user_id, post_id) VALUES
(2, 1), (3, 1), (1, 2), (3, 2), (1, 3), (2, 3), (1, 4), (3, 5), (2, 6);

INSERT INTO favorites (user_id, post_id) VALUES
(1, 2), (1, 3), (2, 1), (2, 4), (3, 1), (3, 5);

INSERT INTO follows (follower_id, following_id) VALUES
(1, 2), (1, 3), (2, 1), (3, 1), (3, 2);

INSERT INTO ai_process_records (user_id, post_id, process_type, input_url, output_url, result_text, api_provider, status) VALUES
(1, 1, 'enhance', 'https://images.unsplash.com/photo-1519608487953-e999c86e7455?w=900', 'https://images.unsplash.com/photo-1519608487953-e999c86e7455?w=900', NULL, 'local', 'success'),
(1, 1, 'caption', 'https://images.unsplash.com/photo-1519608487953-e999c86e7455?w=900', NULL, '光影交错间，定格这一刻的美好。', 'local', 'success'),
(2, 2, 'enhance', 'https://images.unsplash.com/photo-1493246507139-91e8fad9978e?w=900', 'https://images.unsplash.com/photo-1493246507139-91e8fad9978e?w=900', NULL, 'local', 'success');
