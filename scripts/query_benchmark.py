"""由 check_monolith 的一次性 MySQL 实例调用。对照同一份数据的查询结果、扫描行数和耗时。"""
from statistics import median


def benchmark(query, migration):
    # 在同一临时库放大列表，并用固定数据分布复现等赞、跨城市和失效队列积压。
    def sql(statement):
        return query({}, statement, True)

    print("MySQL", sql("SELECT VERSION()"))
    sql("""
        SET cte_max_recursion_depth=100001;
        CREATE TABLE sample_ids AS WITH RECURSIVE seq(n) AS
            (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<100000) SELECT n FROM seq;
        INSERT INTO tb_blog(id,user_id,shop_id,title,images,content,liked,hidden)
            SELECT n+10000,n%3000+1,1,'test','test',REPEAT('a',512),n%997,n%43=0 FROM sample_ids;
        INSERT INTO tb_shop(id,name,type_id,images,city,address,x,y,sold,comments,score)
            SELECT n+10000,CONCAT('test',n),1,'img',IF(n%2,'武汉','天津'),'x',0,0,0,0,0 FROM sample_ids;
        INSERT INTO p3_test.cache_invalidation(id,cache_name,cache_key)
            SELECT n,'dish',n FROM sample_ids WHERE n<=10000;
        ANALYZE TABLE tb_blog,tb_shop,p3_test.cache_invalidation;
    """)

    def measure(label, *statements):
        # 取服务端上一条语句耗时，排除 mysql 进程启动。多条查询先按轮次求和。
        timer = """
            SELECT 'METRIC',TIMER_WAIT/1000000000,ROWS_EXAMINED
            FROM performance_schema.events_statements_history
            WHERE THREAD_ID=PS_CURRENT_THREAD_ID() ORDER BY EVENT_ID DESC LIMIT 1;
        """
        batch = ''.join(statement + ';\n' + timer for statement in statements)
        lines = sql(batch * 12).splitlines()
        samples = [line.split('\t')[1:] for line in lines if line.startswith('METRIC\t')]
        width = len(statements)
        if len(samples) != 12 * width:
            raise RuntimeError('缺少 performance_schema 采样记录')
        times, scans = [[sum(float(row[col]) for row in samples[start:start+width])
                         for start in range(2*width, len(samples), width)] for col in (0, 1)]
        print(f'{label}: {median(times):.4f} ms, 扫描 {median(scans):g} 行')
        return median(scans)

    def compare(label, baseline, optimized):
        if sql(baseline) != sql(';'.join(optimized)):
            raise RuntimeError(label + ' 查询结果不同')
        old = measure(label + ' 原查询', baseline)
        new = measure(label + ' 优化后', *optimized)
        if new >= old:
            raise RuntimeError(label + ' 未减少扫描行数，请检查执行计划')

    # 每次更新同一批 100 行，将维护点赞索引的开销与读性能分开记录。
    write = "UPDATE tb_blog SET liked=liked+1 WHERE id BETWEEN 10001 AND 10100"
    measure('点赞计数批量更新 建索引前', write)
    sql(migration + '\nANALYZE TABLE tb_blog;')
    measure('点赞计数批量更新 建索引后', write)

    for label, index, condition in (
        ('热门笔记', 'idx_blog_hot', 'hidden=0 ORDER BY liked DESC,id DESC'),
        ('我的笔记', 'idx_blog_user', 'user_id=55 AND hidden=0 ORDER BY id DESC'),
    ):
        statement = 'SELECT * FROM tb_blog {} WHERE ' + condition + ' LIMIT 10'
        compare(label, statement.format('IGNORE INDEX (' + index + ')'), [statement.format('')])
    pending = """SELECT EXISTS(SELECT 1 FROM p3_test.cache_invalidation {}
                 WHERE cache_name='dish' AND cache_key='missing')"""
    compare('集群失效检查', pending.format('IGNORE INDEX (idx_cache_lookup)'), [pending.format('')])
    shop = "SELECT * FROM tb_shop WHERE city='武汉' "
    compare('推荐首页', shop + 'ORDER BY (id=90001) DESC,id LIMIT 10',
            [shop + 'AND id=90001', shop + 'AND id<>90001 ORDER BY id LIMIT 9'])
    # 时间戳相同的热读只传元数据。记录节省的实际字段长度，不将它换算为端到端延迟。
    print('笔记热读省略文本字节', sql("""SELECT LENGTH(title)+LENGTH(images)+LENGTH(content)
                                         FROM tb_blog WHERE id=10001"""))
