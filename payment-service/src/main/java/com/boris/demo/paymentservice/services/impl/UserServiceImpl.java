package com.boris.demo.paymentservice.services.impl;

import com.boris.demo.paymentservice.entity.PaymentMethodEntity;
import com.boris.demo.paymentservice.entity.UserEntity;
import com.boris.demo.paymentservice.exception.ApiException;
import com.boris.demo.paymentservice.mappers.UsersMapper;
import com.boris.demo.paymentservice.model.CreateUserRequest;
import com.boris.demo.paymentservice.model.PageDTO;
import com.boris.demo.paymentservice.model.PaymentMethodRequest;
import com.boris.demo.paymentservice.model.User;
import com.boris.demo.paymentservice.repository.JpaUserRepository;
import com.boris.demo.paymentservice.security.CardTokenizer;
import com.boris.demo.paymentservice.services.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Transactional
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UsersMapper usersMapper;
    private final JpaUserRepository jpaUserRepository;
    private final CardTokenizer cardTokenizer;

    @Override
    public User createUser(String subject, CreateUserRequest request) {
        if (jpaUserRepository.existsBySubject(subject)) {
            throw ApiException.conflict("A user already exists for this account");
        }
        if (!jpaUserRepository.findByFullName(request.fullName()).isEmpty()) {
            throw ApiException.conflict("A user with this full name already exists");
        }
        UserEntity userEntity = new UserEntity();
        userEntity.setSubject(subject);
        userEntity.setFullName(request.fullName());
        userEntity.setEmail(request.email());
        request.paymentMethods().forEach(m -> userEntity.getPaymentMethods().add(tokenize(m)));
        return usersMapper.userEntityToUser(jpaUserRepository.save(userEntity));
    }

    @Override
    public User getUserById(UUID id) {
        return jpaUserRepository.findById(id)
                .map(usersMapper::userEntityToUser)
                .orElseThrow(() -> ApiException.notFound("User not found"));
    }

    @Override
    public PageDTO<User> findUsersByNameQuery(String query, int page, int size) {
        Page<UserEntity> pageEntity = jpaUserRepository.findByFullNameIgnoreCaseContaining(query, PageRequest.of(page, size));
        PageDTO<User> pageDTO = new PageDTO<>();
        pageDTO.setPageNumber(pageEntity.getNumber());
        pageDTO.setTotalElements(pageEntity.getTotalElements());
        pageDTO.setTotalPages(pageEntity.getTotalPages());
        pageDTO.setContent(pageEntity.getContent().stream().map(usersMapper::userEntityToUser).toList());
        return pageDTO;
    }

    @Override
    public User addPaymentMethod(String subject, UUID userId, PaymentMethodRequest paymentMethod) {
        UserEntity userEntity = jpaUserRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("User not found"));
        if (!subject.equals(userEntity.getSubject())) {
            throw ApiException.forbidden("You can only add payment methods to your own user");
        }
        userEntity.getPaymentMethods().add(tokenize(paymentMethod));
        return usersMapper.userEntityToUser(jpaUserRepository.save(userEntity));
    }

    private PaymentMethodEntity tokenize(PaymentMethodRequest request) {
        CardTokenizer.TokenizedPaymentMethod tokenized =
                cardTokenizer.tokenize(request.paymentMethodName(), request.paymentData());
        PaymentMethodEntity entity = new PaymentMethodEntity();
        entity.setPaymentMethodName(request.paymentMethodName());
        entity.setProviderToken(tokenized.token());
        entity.setLast4(tokenized.last4());
        return entity;
    }
}
