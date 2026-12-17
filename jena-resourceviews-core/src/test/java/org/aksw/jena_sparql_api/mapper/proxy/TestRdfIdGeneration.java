package org.aksw.jena_sparql_api.mapper.proxy;

import java.util.Arrays;
import java.util.Set;

import org.aksw.jenax.annotation.reprogen.HashId;
import org.aksw.jenax.annotation.reprogen.Iri;
import org.aksw.jenax.annotation.reprogen.ResourceView;
import org.aksw.jenax.reprogen.core.JenaPluginUtils;
import org.aksw.jenax.reprogen.core.MapperProxyUtils;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import com.google.common.hash.HashCode;
import com.google.common.io.BaseEncoding;

public class TestRdfIdGeneration {

    @ResourceView
    public static interface Person extends Resource {
        @HashId
        @Iri("http://xmlns.com/foaf/0.1/firstName")
        String getFirstName();
        Person setFirstName(String firstName);

        @HashId
        @Iri("http://xmlns.com/foaf/0.1/lastName")
        String getLastName();
        Person setLastName(String lastName);

        @HashId
        @Iri("http://xmlns.com/foaf/0.1/age")
        Integer getAge();
        Integer setAge(Integer age);

        @Iri("http://xmlns.com/foaf/0.1/skills")
        Set<String> getSkills();
    }

    @ResourceView
    public static interface Department extends Resource {
        @HashId
        @Iri("eg:member")
        Set<Person> getMembers();
    }

    @Test
    public void test() {
        JenaPluginUtils.registerResourceClasses(Person.class, Department.class);

        Model m = ModelFactory.createDefaultModel();

        Person ana = m.createResource().as(Person.class);
        ana.setFirstName("Ana").setLastName("Ana").setAge(20);

        Person bob = m.createResource().as(Person.class);
        bob.setFirstName("Bob").setLastName("Bob").setAge(20);

        HashCode anaHash = MapperProxyUtils.getHashId(ana).getHashId(ana);
        HashCode bobHash = MapperProxyUtils.getHashId(bob).getHashId(bob);

//      System.out.println("Ana: " + MapperProxyUtils.getHashId(ana).getHashId(ana));
//      System.out.println("Bob: " + MapperProxyUtils.getHashId(bob).getHashId(bob));

        // Different values for the @HashId properties yield different hash ids
        Assertions.assertNotEquals(anaHash, bobHash);

        bob.getSkills().add("Semantic Web");

        // Turn bob into ana
        bob.setFirstName("Ana").setLastName("Ana").setAge(20);
        HashCode bobAsAna = MapperProxyUtils.getHashId(bob).getHashId(bob);

//      System.out.println("Bob as Ana: " + MapperProxyUtils.getHashId(bob).getHashId(bob));

        // The hash id is computed from the @HashId properties only - skills do not participate,
        // and the result depends purely on content (computed independently here)
        Assertions.assertEquals(anaHash, bobAsAna);


        Department dep = m.createResource().as(Department.class);
        HashCode depEmpty = MapperProxyUtils.getHashId(dep).getHashId(dep);

//      System.out.println("dep: " + MapperProxyUtils.getHashId(dep).getHashId(dep));

        dep.getMembers().addAll(Arrays.asList(ana, bob));
        HashCode depWithMembers = MapperProxyUtils.getHashId(dep).getHashId(dep);

//      System.out.println("dep: " + MapperProxyUtils.getHashId(dep).getHashId(dep));

        // Members contribute to the hash id of the department
        Assertions.assertNotEquals(depEmpty, depWithMembers);

        dep.getMembers().clear();
        HashCode depCleared = MapperProxyUtils.getHashId(dep).getHashId(dep);

//      System.out.println("dep: " + MapperProxyUtils.getHashId(dep).getHashId(dep));

        // Removing all members restores the initial state - hashing is content-based and deterministic
        Assertions.assertEquals(depEmpty, depCleared);

//      System.out.println("Bob's RDF graph: " + bob);

    }
}
