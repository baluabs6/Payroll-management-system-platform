package com.payroll.employee;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ChangeRequestRepository extends MongoRepository<ChangeRequest, String> {
    List<ChangeRequest> findByStatusOrderByRequestedAtDesc(String status);
    List<ChangeRequest> findAllByOrderByRequestedAtDesc();
}
