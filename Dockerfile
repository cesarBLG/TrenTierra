FROM alpine:3.20

COPY server_tt /bin/
RUN adduser -D -H trentierra
USER trentierra
CMD ["/bin/server_tt"]
