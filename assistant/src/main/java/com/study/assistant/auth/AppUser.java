package com.study.assistant.auth;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "users")
public record AppUser(@Id String username, String passwordHash) {


}