-- 每个测试独享当前连接的临时表，允许跨事务验证回滚。禁止清理同名永久表。
drop table if exists pg_temp.guide_material, pg_temp.guide_order, pg_temp.guide_log, pg_temp.guide_org;
drop table if exists pg_temp.guide_int_item, pg_temp.guide_text_item;
create temporary table guide_int_item (id integer primary key, tenant text, enabled boolean, name text);
insert into guide_int_item values
 (12034,'T1',true,'other'),(88,'T1',true,'blue'),(203,'T1',false,'blue'),(2039,'T2',true,'blue');
create temporary table guide_text_item (id text primary key, tenant text, enabled boolean, name text);
insert into guide_text_item values
 ('A-12034-X','T1',true,'other'),('B-88','T1',true,'blue'),('A-12','T1',false,'blue'),('A-123','T2',true,'blue');

create temporary table guide_org (id bigint primary key, tenant text, code text, name text);
insert into guide_org values
 (11,'T1','A','Alpha'),(12,'T1','B','Beta'),(13,'T1','C','Gamma'),
 (14,'T1','D','Empty'),(15,'T2','A','Foreign');
create temporary table guide_material (
 id bigint primary key, tenant text, enabled boolean, name text, code text,
 prod_org text, prod_user text, sales_org text, sales_user text, creator text,
 profile jsonb default '{"keep":7,"nickname":"old"}', history jsonb default '{"oldNickname":"Ana"}'
);
insert into guide_material(id,tenant,enabled,name,code,prod_org,prod_user,sales_org,sales_user,creator) values
 (1,'T1',true,'blue','x','A','U','B','V','V'),
 (2,'T1',true,'x','blue-2','B','V','A','U','V'),
 (3,'T1',true,'x','x','A','V','B','U','V'),
 (4,'T1',true,'blue','x','B','V','B','V','U'),
 (5,'T1',false,'blue','x','A','U','B','V','V'),
 (6,'T1',true,'x','blue-6','A','V','B','V','V'),
 (7,'T2',true,'blue','x','A','U','A','U','U'),
 (8,'T1',true,null,null,null,null,null,null,null);
update pg_temp.guide_material set history='{"oldNickname":"Bo"}' where id=2;

create temporary table guide_order (
 id bigint primary key, tenant text, org text, status text, amount numeric, deleted boolean,
 revision integer default 7, vip boolean default false, memo text, events jsonb
);
insert into guide_order(id,tenant,org,status,amount,deleted) values
 (1,'T1','A','PAID',20,false),(2,'T1','A','DONE',120,false),
 (3,'T1','A','DONE',80,false),(4,'T1','A','PAID',40,true),
 (5,'T1','B','DONE',100,false),(6,'T1','B','VOID',50,false),
 (7,'T1','C','PAID',null,false),(8,'T1','C','PAID',30,false),
 (9,'T2','A','PAID',999,false);
create temporary table guide_log (id bigint primary key, action text not null);
