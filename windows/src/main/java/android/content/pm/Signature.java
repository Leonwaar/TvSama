package android.content.pm;

public class Signature {
    private final byte[] bytes;
    public Signature(byte[] bytes) { this.bytes = bytes; }
    public byte[] toByteArray() { return bytes.clone(); }
    @Override public boolean equals(Object o) { return o instanceof Signature && java.util.Arrays.equals(bytes, ((Signature) o).bytes); }
    @Override public int hashCode() { return java.util.Arrays.hashCode(bytes); }
}
