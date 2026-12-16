package com.levin.commons.dao.domain;

import com.levin.commons.dao.domain.support.AbstractNamedEntityObject;
import com.levin.commons.service.domain.Desc;
import com.levin.commons.service.domain.InjectVar;
import lombok.Data;
import lombok.experimental.Accessors;
import lombok.experimental.FieldNameConstants;

import jakarta.persistence.*;
import java.util.List;

/**
 * Created by echo on 2015/11/17.
 */
@Entity(name = "jpa_dao_test_Task")
@Table(uniqueConstraints = {
      //  @UniqueConstraint(columnNames = {"uuid"})
})
@Data
@Accessors(chain = true)
@FieldNameConstants
public class Task
        extends AbstractNamedEntityObject
        implements StatefulObject {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Override
    @SuppressWarnings("unchecked")
    public <ID extends java.io.Serializable> ID getId() {
        return (ID) id;
    }

    @Column
    String state;

    @Column
    String area;

    @ManyToOne
    @JoinColumn(name = "user_id")
    User user;

    @Desc("任务等分")
    Integer score;

    String description;

    @Desc("参与者列表，Json List")
    @InjectVar(domain = {"default", "dao"}, converter = TaskActionsConverter.class,
            expectBaseType = List.class, expectGenericTypes = Integer.class, isRequired = "false")
    @Column(columnDefinition = "text")
    String actions;

}
