package com.dkp.content;

import com.dkp.content.entity.Content;
import com.dkp.content.repository.ContentRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ContentDataInitializer implements CommandLineRunner {

    private final ContentRepository contentRepository;

    public ContentDataInitializer(ContentRepository contentRepository) {
        this.contentRepository = contentRepository;
    }

    @Override
    public void run(String... args) {
        if (contentRepository.count() > 0) {
            return;
        }

        contentRepository.saveAll(List.of(
                new Content(
                        null,
                        "Service-Oriented Architecture & Microservices Engineering",
                        "Dr. K. L. Rao",
                        "BOOK",
                        "Computer Science",
                        "A comprehensive guide to building resilient, loosely-coupled distributed systems using microservices and enterprise service architecture.",
                        "https://example.com/resources/soa-microservices"
                ),
                new Content(
                        null,
                        "Distributed Consensus & Fault Tolerance in Cloud Networks",
                        "Divishka Bypilla & Team",
                        "ARTICLE",
                        "Cloud Computing",
                        "An in-depth research publication analyzing Byzantine fault tolerance, Paxos, Raft, and distributed consensus mechanisms across cloud clusters.",
                        "https://example.com/resources/distributed-consensus"
                ),
                new Content(
                        null,
                        "Modern Cryptographic Protocols: JWT, OAuth2, and Zero-Trust",
                        "IEEE Transactions on Software Security",
                        "JOURNAL",
                        "Security",
                        "Technical specifications and security analysis of modern identity, token-based authorization with JWT, OAuth 2.0 flows, and zero-trust network architectures.",
                        "https://example.com/resources/cryptographic-protocols"
                ),
                new Content(
                        null,
                        "Artificial Intelligence Systems & LLM Agent Orchestration",
                        "Kilari Hemalatha",
                        "BOOK",
                        "Artificial Intelligence",
                        "Practical frameworks for designing autonomous AI agents, multi-agent coordination, and large language model orchestration in enterprise workflows.",
                        "https://example.com/resources/ai-agent-systems"
                )
        ));
    }
}