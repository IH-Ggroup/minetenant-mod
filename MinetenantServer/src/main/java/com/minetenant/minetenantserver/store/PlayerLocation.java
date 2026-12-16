package com.minetenant.minetenantserver.store;

/** Serverが持つplayerの目の位置。 */
public record PlayerLocation(String dimension, double x, double y, double z) {
}
