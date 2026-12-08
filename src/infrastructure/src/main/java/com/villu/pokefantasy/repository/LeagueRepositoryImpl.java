package com.villu.pokefantasy.repository;

import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.LeagueMember;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;
import java.util.Optional;

@Component
@Slf4j
public class LeagueRepositoryImpl implements LeagueRepository {

    private final MongoTemplate mongoTemplate;

    public LeagueRepositoryImpl(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public LeagueEntity save(LeagueEntity league) {
        return mongoTemplate.save(league);
    }

    @Override
    public Optional<LeagueEntity> findById(String id) {
        return Optional.ofNullable(mongoTemplate.findById(id, LeagueEntity.class));
    }

    @Override
    public long countByCreatedBy(String username) {
        return mongoTemplate.count(new Query(Criteria.where("createdBy").is(username)), LeagueEntity.class);
    }

    @Override
    public List<LeagueEntity> findByMemberUsername(String username) {
        Query query = new Query(Criteria.where("members.username").is(username));
        return mongoTemplate.find(query, LeagueEntity.class);
    }

    @Override
    public List<LeagueEntity> findAll() {
        return mongoTemplate.findAll(LeagueEntity.class);
    }

    @Override
    public void addMember(String leagueId, LeagueMember member) {
        Query query = new Query(Criteria.where("_id").is(leagueId));
        // Incrementa version para que un save() posterior con la liga desactualizada falle en vez de pisar el cambio.
        Update update = new Update().push("members", member).inc("version", 1);
        mongoTemplate.updateFirst(query, update, LeagueEntity.class);
    }

    @Override
    public void removeMember(String leagueId, String username) {
        Query query = new Query(Criteria.where("_id").is(leagueId));
        Update update = new Update().pull("members", new Query(Criteria.where("username").is(username)))
                .inc("version", 1);
        mongoTemplate.updateFirst(query, update, LeagueEntity.class);
    }

    @Override
    public void deleteById(String leagueId) {
        mongoTemplate.remove(Query.query(Criteria.where("_id").is(leagueId)), LeagueEntity.class);
    }

    @Override
    public void anonymizeUser(String username, String replacement) {
        mongoTemplate.updateMulti(Query.query(Criteria.where("createdBy").is(username)),
                new Update().set("createdBy", replacement).inc("version", 1), LeagueEntity.class);
    }

    @Override
    public List<LeagueEntity> findByNameContaining(String text, int limit) {
        Pattern pattern = Pattern.compile(Pattern.quote(text), Pattern.CASE_INSENSITIVE);
        Query query = Query.query(Criteria.where("name").regex(pattern)).with(Sort.by("name")).limit(limit);
        return mongoTemplate.find(query, LeagueEntity.class);
    }

    @Override
    public List<LeagueEntity> findExpressInPlay(Collection<String> saturdays) {
        Query query = Query.query(Criteria.where("format").is(LeagueFormat.EXPRESS.name())
                .and("expressWeekend").in(saturdays));
        return mongoTemplate.find(query, LeagueEntity.class);
    }
}
