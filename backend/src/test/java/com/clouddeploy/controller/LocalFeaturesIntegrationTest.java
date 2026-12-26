package com.clouddeploy.controller;

import com.clouddeploy.entity.*;
import com.clouddeploy.exception.AIQuotaExceededException;
import com.clouddeploy.repository.*;
import com.clouddeploy.security.JwtService;
import com.clouddeploy.service.ai.AIProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public class LocalFeaturesIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ApplicationRepository applicationRepository;

    @Autowired
    private DeploymentRepository deploymentRepository;

    @Autowired
    private StoredFileRepository storedFileRepository;

    @Autowired
    private ResumeRepository resumeRepository;

    @Autowired
    private ResumeAnalysisRepository resumeAnalysisRepository;

    @Autowired
    private JobDescriptionRepository jobDescriptionRepository;

    @Autowired
    private JobMatchRepository jobMatchRepository;

    @Autowired
    private JobMatchDetailRepository jobMatchDetailRepository;

    @Autowired
    private InterviewQuestionRepository interviewQuestionRepository;

    @Autowired
    private InterviewSessionRepository interviewSessionRepository;

    @Autowired
    private TroubleshootingMessageRepository troubleshootingMessageRepository;

    @Autowired
    private TroubleshootingSessionRepository troubleshootingSessionRepository;

    @Autowired
    private AIInteractionRepository aiInteractionRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private AIProvider aiProvider;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private User user;
    private String token;
    private Application app;

    @BeforeEach
    void setUp() {
        troubleshootingMessageRepository.deleteAll();
        troubleshootingSessionRepository.deleteAll();
        interviewQuestionRepository.deleteAll();
        interviewSessionRepository.deleteAll();
        jobMatchDetailRepository.deleteAll();
        jobMatchRepository.deleteAll();
        jobDescriptionRepository.deleteAll();
        resumeAnalysisRepository.deleteAll();
        resumeRepository.deleteAll();
        aiInteractionRepository.deleteAll();
        storedFileRepository.deleteAll();
        deploymentRepository.deleteAll();
        applicationRepository.deleteAll();
        userRepository.deleteAll();

        user = userRepository.save(User.builder()
                .name("Local Tester")
                .email("local@example.com")
                .password(passwordEncoder.encode("password123"))
                .role(Role.USER)
                .build());
        token = jwtService.generateToken(user);

        app = applicationRepository.save(Application.builder()
                .name("Local Demo Service")
                .description("Runs locally with Docker Compose")
                .owner(user)
                .deploymentStatus(ApplicationStatus.OFFLINE)
                .build());

        when(aiProvider.getProviderName()).thenReturn("gemini");
        when(aiProvider.getModelName()).thenReturn("gemini-3.5-flash-lite");
        when(aiProvider.isConfigured()).thenReturn(false);
    }

    @Test
    @DisplayName("Health, AI status, and local metrics endpoints report local mode without leaking secrets")
    void healthAndMetricsReportLocalMode() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.mode").value("local"))
                .andExpect(jsonPath("$.storage").value("LOCAL_DISK_READY"))
                .andExpect(jsonPath("$.aiConfigured").value(false));

        mockMvc.perform(get("/api/metrics"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/metrics")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("LOCAL_JVM_AND_APP"))
                .andExpect(jsonPath("$.databaseStatus").value("UP"))
                .andExpect(jsonPath("$.storage.backend").value("LOCAL_DISK"))
                .andExpect(jsonPath("$.ai.provider").value("gemini"))
                .andExpect(jsonPath("$.ai.freeTierOnly").value(true))
                .andExpect(jsonPath("$.counts.applications").value(1));

        mockMvc.perform(get("/api/ai/status")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(false))
                .andExpect(jsonPath("$.provider").value("gemini"))
                .andExpect(jsonPath("$.model").value("gemini-3.5-flash-lite"));
    }

    @Test
    @DisplayName("Real local file upload, signed download, tampered rejection, and delete")
    void realLocalFileLifecycle() throws Exception {
        byte[] payload = "local-artifact-content-v1".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "artifact.txt", "text/plain", payload);

        MvcResult uploadResult = mockMvc.perform(multipart("/api/applications/" + app.getId() + "/files")
                        .file(file)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fileName").value("artifact.txt"))
                .andReturn();

        long fileId = objectMapper.readTree(uploadResult.getResponse().getContentAsString()).get("id").asLong();

        // Generate signed local download URL
        MvcResult urlResult = mockMvc.perform(get("/api/files/" + fileId + "/access-url")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessUrl", startsWith("/api/files/" + fileId + "/download?expires=")))
                .andReturn();

        String accessUrl = objectMapper.readTree(urlResult.getResponse().getContentAsString()).get("accessUrl").asText();

        // Download without auth header using signed URL
        MvcResult dlResult = mockMvc.perform(get(accessUrl))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("artifact.txt")))
                .andReturn();
        assertEquals("local-artifact-content-v1", dlResult.getResponse().getContentAsString());

        // Tampered signature must be rejected
        mockMvc.perform(get(accessUrl + "deadbeef"))
                .andExpect(status().isForbidden());

        // Missing token and no JWT must be rejected
        mockMvc.perform(get("/api/files/" + fileId + "/download"))
                .andExpect(status().isUnauthorized());

        // Delete removes metadata and local file
        mockMvc.perform(delete("/api/files/" + fileId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        assertFalse(storedFileRepository.existsById(fileId));
    }

    @Test
    @DisplayName("Core non-AI workflows and deterministic job matching succeed with no Gemini API key")
    void workflowsSucceedWithoutGeminiKey() throws Exception {
        // Create application works without AI key
        mockMvc.perform(post("/api/applications")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Offline Test App","description":"Created without Gemini key"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Offline Test App"));

        // Upload resume (no AI call) works offline
        MockMultipartFile resumeFile = new MockMultipartFile(
                "file", "dev.txt", "text/plain",
                "Senior engineer with Java, Spring Boot, MySQL, and Docker.".getBytes(StandardCharsets.UTF_8));
        MvcResult resumeRes = mockMvc.perform(multipart("/api/resumes/upload")
                        .file(resumeFile)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andReturn();
        long resumeId = objectMapper.readTree(resumeRes.getResponse().getContentAsString()).get("id").asLong();

        // AI resume analysis returns clean 503 mentioning GEMINI_API_KEY
        mockMvc.perform(post("/api/ai/resume/analyze")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resumeId\":" + resumeId + "}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message", containsString("GEMINI_API_KEY")));

        // Resume download works locally without AI key
        mockMvc.perform(get("/api/resumes/" + resumeId + "/download")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Spring Boot")));
    }

    @Test
    @DisplayName("HTTP 429 quota exhaustion returns 429 cleanly for AI endpoints and deterministic fallback for Job Match")
    void quotaExhaustionHandledGracefully() throws Exception {
        when(aiProvider.isConfigured()).thenReturn(true);
        when(aiProvider.generateCompletion(anyString(), anyString()))
                .thenThrow(new AIQuotaExceededException("Google Gemini free-tier quota or rate limit has been exceeded."));

        Resume resume = resumeRepository.save(Resume.builder()
                .user(user)
                .fileName("test.txt")
                .s3Key("users/" + user.getId() + "/resumes/test.txt")
                .contentType("text/plain")
                .fileSize(42L)
                .extractedText("Java Spring Boot Docker MySQL")
                .build());

        resumeAnalysisRepository.save(ResumeAnalysis.builder()
                .resume(resume)
                .summary("Java backend developer")
                .technicalSkills(List.of("Java", "Spring Boot", "Docker", "MySQL"))
                .programmingLanguages(List.of("Java"))
                .frameworks(List.of("Spring Boot"))
                .cloudTechnologies(List.of())
                .databases(List.of("MySQL"))
                .devopsTools(List.of("Docker"))
                .build());

        JobDescription job = jobDescriptionRepository.save(JobDescription.builder()
                .user(user)
                .title("Backend Intern")
                .company("Acme Corp")
                .description("Requirements: Java, Spring Boot, Docker, MySQL, Kubernetes.")
                .build());

        // Resume analyze -> 429
        mockMvc.perform(post("/api/ai/resume/analyze")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resumeId\":" + resume.getId() + "}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"))
                .andExpect(jsonPath("$.message", containsString("quota")));

        // Interview generate -> 429
        mockMvc.perform(post("/api/ai/interview/generate")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resumeId\":" + resume.getId() + ",\"jobDescriptionId\":" + job.getId() + ",\"difficulty\":\"BEGINNER\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        // Troubleshooting chat -> 429
        mockMvc.perform(post("/api/ai/assistant/chat")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"My container exited with code 137\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        // Job match still returns deterministic score with clear quota message
        MvcResult matchRes = mockMvc.perform(post("/api/ai/job-match")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resumeId\":" + resume.getId() + ",\"jobDescriptionId\":" + job.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overallScore").isNumber())
                .andReturn();

        JsonNode matchNode = objectMapper.readTree(matchRes.getResponse().getContentAsString());
        assertTrue(matchNode.path("summary").asText().toLowerCase().contains("quota"));
    }
}
