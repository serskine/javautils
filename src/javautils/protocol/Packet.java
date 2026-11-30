package javautils.protocol;

import java.util.Optional;

public class Packet<Payload> {
    private MessageId messageId, responseFrom;
    private Address source, destination, respondTo;
    private Payload payload;

    /**
     * Identifies the packet
     * @return
     */
    public MessageId getMessageId() {
        return messageId;
    }

    public void setMessageId(MessageId messageId) {
        this.messageId = messageId;
    }

    /**
     * Indicates the packet we are responding from
     * @return null if not present
     */
    public MessageId getResponseFrom() {
        return responseFrom;
    }

    public void setResponseFrom(MessageId responseTo) {
        this.responseFrom = responseTo;
    }

    /**
     * Indicates the packet we are responding from in an optional
     * @return Optional.empty() if its not a response
     */
    public Optional<MessageId> responseFrom() {
        return Optional.ofNullable(getResponseFrom());
    }


    /**
     * Indicates the target we are sending the packet to
     * @return
     */
    public Address getDestination() {
        return destination;
    }

    public void setDestination(Address destination) {
        this.destination = destination;
    }

    /**
     * Indicates the source we are getting the message from
     * @return
     */
    public Address getSource() {
        return source;
    }

    public void setSource(Address source) {
        this.source = source;
    }

    /**
     * Returns the value of the payload. This should contain the content of the message
     * @return
     */
    public Payload getPayload() {
        return payload;
    }

    public void setPayload(Payload payload) {
        this.payload = payload;
    }

    /**
     * Returns the value of the payload in an optional
     * @return Optional.empty() if no payload exists
     */
    public Optional<Payload> payload() {
        return Optional.ofNullable(getPayload());
    }

    /**
     * Indicates where we would expect a response to be sent to. Often it's the same as the source but not always. We might
     * want the message to be sent elsewhere or not at all
     * @return null if we don't expect a response.
     */
    public Address getRespondTo() {
        return respondTo;
    }

    public void setRespondTo(Address respondTo) {
        this.respondTo = respondTo;
    }

    /**
     * Returns the address we expect the response to be sent to. Often it's the same as the source but not always.
     * @return Optional.empty() if we don't expect a response.
     */
    public Optional<Address> respondTo() {
        return Optional.ofNullable(getRespondTo());
    }
}
