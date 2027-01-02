package com.truholdem.mapper;

import com.truholdem.dto.UserProfileDto;
import com.truholdem.model.Role;
import com.truholdem.model.User;
import org.mapstruct.Mapper;

import java.util.List;

@Mapper(componentModel = "spring")
public interface UserMapper {

    UserProfileDto toProfileDto(User user);

    List<UserProfileDto> toProfileDtos(List<User> users);

    default String toName(Role role) {
        return role.getName();
    }
}
