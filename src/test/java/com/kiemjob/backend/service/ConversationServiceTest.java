package com.kiemjob.backend.service;

import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.entity.Conversation;
import com.kiemjob.backend.entity.Recruiter;
import com.kiemjob.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConversationServiceTest {

    @Mock
    private ConversationRepository conversationRepository;
    @Mock
    private MessageRepository messageRepository;
    @Mock
    private CandidateRepository candidateRepository;
    @Mock
    private RecruiterRepository recruiterRepository;
    @Mock
    private CompanyRepository companyRepository;
    @Mock
    private AccountRepository accountRepository;

    @InjectMocks
    private ConversationService conversationService;

    private Conversation conversation;
    private Account candidateAccount;
    private Account recruiterAccount;
    private Candidate candidate;
    private Recruiter recruiter;

    @BeforeEach
    void setUp() {
        conversation = new Conversation();
        conversation.setId(100L);
        conversation.setCandidateId(10L);
        conversation.setRecruiterId(20L);

        candidateAccount = new Account();
        candidateAccount.setId(1L);
        candidateAccount.setEmail("candidate@kiemjob.com");
        candidateAccount.setRole("candidate");

        recruiterAccount = new Account();
        recruiterAccount.setId(2L);
        recruiterAccount.setEmail("recruiter@kiemjob.com");
        recruiterAccount.setRole("recruiter");

        candidate = new Candidate();
        ReflectionTestUtils.setField(candidate, "id", 10L);
        candidate.setAccountId(1L);
        candidate.setFullname("Nguyen Van A");

        recruiter = new Recruiter();
        ReflectionTestUtils.setField(recruiter, "id", 20L);
        recruiter.setAccountId(2L);
        recruiter.setFullName("Tran Thi B");
    }

    @Test
    @DisplayName("getRecipientEmail: Khi người gửi là Ứng viên -> trả về email Nhà tuyển dụng")
    void getRecipientEmail_whenSenderIsCandidate_returnsRecruiterEmail() {
        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(accountRepository.findByEmailIgnoreCase("candidate@kiemjob.com")).thenReturn(Optional.of(candidateAccount));
        when(candidateRepository.findByAccountId(1L)).thenReturn(Optional.of(candidate));
        when(recruiterRepository.findById(20L)).thenReturn(Optional.of(recruiter));
        when(accountRepository.findById(2L)).thenReturn(Optional.of(recruiterAccount));

        String recipientEmail = conversationService.getRecipientEmail(100L, "candidate@kiemjob.com");

        assertThat(recipientEmail).isEqualTo("recruiter@kiemjob.com");
    }

    @Test
    @DisplayName("getRecipientEmail: Khi người gửi là Nhà tuyển dụng -> trả về email Ứng viên")
    void getRecipientEmail_whenSenderIsRecruiter_returnsCandidateEmail() {
        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(accountRepository.findByEmailIgnoreCase("recruiter@kiemjob.com")).thenReturn(Optional.of(recruiterAccount));
        when(candidateRepository.findByAccountId(2L)).thenReturn(Optional.empty());
        when(recruiterRepository.findByAccountId(2L)).thenReturn(Optional.of(recruiter));
        when(candidateRepository.findById(10L)).thenReturn(Optional.of(candidate));
        when(accountRepository.findById(1L)).thenReturn(Optional.of(candidateAccount));

        String recipientEmail = conversationService.getRecipientEmail(100L, "recruiter@kiemjob.com");

        assertThat(recipientEmail).isEqualTo("candidate@kiemjob.com");
    }

    @Test
    @DisplayName("getRecipientEmail: Người gửi không thuộc cuộc hội thoại -> ném 403 FORBIDDEN")
    void getRecipientEmail_whenSenderNotParticipant_throwsForbidden() {
        Account outsiderAccount = new Account();
        outsiderAccount.setId(99L);
        outsiderAccount.setEmail("outsider@kiemjob.com");
        outsiderAccount.setRole("candidate");

        Candidate outsider = new Candidate();
        ReflectionTestUtils.setField(outsider, "id", 999L);
        outsider.setAccountId(99L);

        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(accountRepository.findByEmailIgnoreCase("outsider@kiemjob.com")).thenReturn(Optional.of(outsiderAccount));
        when(candidateRepository.findByAccountId(99L)).thenReturn(Optional.of(outsider));

        assertThatThrownBy(() -> conversationService.getRecipientEmail(100L, "outsider@kiemjob.com"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(rse.getReason()).contains("không có quyền truy cập");
                });
    }

    @Test
    @DisplayName("getRecipientEmail: Cuộc hội thoại không tồn tại -> ném 404 NOT_FOUND")
    void getRecipientEmail_whenConversationNotFound_throwsNotFound() {
        when(conversationRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> conversationService.getRecipientEmail(999L, "candidate@kiemjob.com"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(rse.getReason()).contains("Không tìm thấy cuộc hội thoại");
                });
    }
}
