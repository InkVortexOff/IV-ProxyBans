package ru.inkvortex.proxybans.model;

import java.util.List;

public record PlayerProfile(
        String uuid,
        String currentName,
        long firstSeen,
        long lastSeen,
        List<NameRecord> names,
        List<AddressRecord> addresses
) {

    public List<String> knownNames() {
        return names.stream()
                .map(NameRecord::name)
                .distinct()
                .toList();
    }

    public List<String> knownAddresses() {
        return addresses.stream()
                .map(AddressRecord::address)
                .distinct()
                .toList();
    }

    public record NameRecord(String name, long firstSeen, long lastSeen) {
    }

    public record AddressRecord(String address, long firstSeen, long lastSeen) {
    }
}
