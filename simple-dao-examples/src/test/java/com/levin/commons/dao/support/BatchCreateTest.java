package com.levin.commons.dao.support;

import com.levin.commons.dao.JpaDao;
import com.levin.commons.dao.MiniDao;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class BatchCreateTest {
    @Test
    void defaultAndJpaImplementationsSubmitFullBatchesInOrder() {
        List<List<?>> batches = new ArrayList<>();
        JpaDao target = (JpaDao) Proxy.newProxyInstance(JpaDao.class.getClassLoader(),
                new Class<?>[]{JpaDao.class}, (proxy, method, args) -> {
                    if (method.getName().equals("batchCreate") && method.getParameterCount() == 1) {
                        batches.add(List.copyOf((List<?>) args[0]));
                        return args[0];
                    }
                    return InvocationHandler.invokeDefault(proxy, method, args);
                });
        JpaDaoImpl jpa = new JpaDaoImpl() {
            @Override public JpaDao getDao() { return target; }
        };
        for (MiniDao dao : List.of(target, jpa)) {
            verify(dao, batches, 0, 3, List.of());
            verify(dao, batches, 3, 3, List.of(3));
            verify(dao, batches, 6, 3, List.of(3, 3));
            verify(dao, batches, 7, 3, List.of(3, 3, 1));
            verify(dao, batches, 2, 3, List.of(2));
            verify(dao, batches, 513, 0, List.of(512, 1));
            verify(dao, batches, 5121, 9999, List.of(5120, 1));
        }
    }

    private void verify(MiniDao dao, List<List<?>> batches, int count, int size, List<Integer> expected) {
        batches.clear();
        List<Object> rows = IntStream.range(0, count).mapToObj(i -> (Object) i).toList();
        assertSame(rows, dao.batchCreate(rows, size));
        assertEquals(expected, batches.stream().map(List::size).toList());
        assertEquals(rows, batches.stream().flatMap(List::stream).toList());
    }
}
