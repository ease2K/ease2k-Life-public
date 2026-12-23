package com.ease2k.life.takeout.service;

import com.ease2k.life.takeout.dto.AddressBookUpdateDTO;
import com.ease2k.life.takeout.entity.AddressBook;
import java.util.List;

public interface AddressBookService {

    List<AddressBook> list(AddressBook addressBook);

    void save(AddressBook addressBook);

    AddressBook getById(Long id);

    /**
     * 按当前用户和地址 ID 更新非空字段。
     */
    void update(AddressBookUpdateDTO request);

    void setDefault(AddressBook addressBook);

    void deleteById(Long id);

}
