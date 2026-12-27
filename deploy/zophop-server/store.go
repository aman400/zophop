package main

import (
	"context"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"strings"
	"time"

	"github.com/aws/aws-sdk-go-v2/aws"
	"github.com/aws/aws-sdk-go-v2/credentials"
	"github.com/aws/aws-sdk-go-v2/service/s3"
	"github.com/aws/aws-sdk-go-v2/service/s3/types"
)

type ObjectStore interface {
	BackendName() string
	PutObject(ctx context.Context, key string, body io.Reader, size int64) error
	GetObject(ctx context.Context, key string) (io.ReadCloser, int64, error)
	HeadObject(ctx context.Context, key string) (bool, int64, error)
	DeleteObject(ctx context.Context, key string) error
	PresignPut(ctx context.Context, key string, ttl time.Duration) (string, bool, error)
	PresignGet(ctx context.Context, key string, ttl time.Duration) (string, bool, error)
}

func sanitizeObjectKey(key string) (string, error) {
	clean := strings.TrimPrefix(filepath.ToSlash(strings.TrimSpace(key)), "/")
	if clean == "" || strings.Contains(clean, "..") || strings.ContainsRune(clean, 0) {
		return "", fmt.Errorf("invalid object key")
	}
	return clean, nil
}

// LocalObjectStore stores objects under a root directory (e.g. /data).
type LocalObjectStore struct {
	RootDir string
}

func (l *LocalObjectStore) BackendName() string { return "local" }

func (l *LocalObjectStore) pathFor(key string) (string, error) {
	clean, err := sanitizeObjectKey(key)
	if err != nil {
		return "", err
	}
	full := filepath.Join(l.RootDir, filepath.FromSlash(clean))
	rel, err := filepath.Rel(l.RootDir, full)
	if err != nil || strings.HasPrefix(rel, "..") {
		return "", fmt.Errorf("invalid object path")
	}
	return full, nil
}

func (l *LocalObjectStore) PutObject(_ context.Context, key string, body io.Reader, _ int64) error {
	dest, err := l.pathFor(key)
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(dest), 0755); err != nil {
		return err
	}
	tmp := dest + ".tmp"
	f, err := os.Create(tmp)
	if err != nil {
		return err
	}
	if _, err := io.Copy(f, body); err != nil {
		_ = f.Close()
		_ = os.Remove(tmp)
		return err
	}
	if err := f.Close(); err != nil {
		_ = os.Remove(tmp)
		return err
	}
	return os.Rename(tmp, dest)
}

func (l *LocalObjectStore) GetObject(_ context.Context, key string) (io.ReadCloser, int64, error) {
	dest, err := l.pathFor(key)
	if err != nil {
		return nil, 0, err
	}
	f, err := os.Open(dest)
	if err != nil {
		return nil, 0, err
	}
	info, err := f.Stat()
	if err != nil {
		_ = f.Close()
		return nil, 0, err
	}
	return f, info.Size(), nil
}

func (l *LocalObjectStore) HeadObject(_ context.Context, key string) (bool, int64, error) {
	dest, err := l.pathFor(key)
	if err != nil {
		return false, 0, err
	}
	info, err := os.Stat(dest)
	if err != nil {
		if os.IsNotExist(err) {
			return false, 0, nil
		}
		return false, 0, err
	}
	return !info.IsDir(), info.Size(), nil
}

func (l *LocalObjectStore) DeleteObject(_ context.Context, key string) error {
	dest, err := l.pathFor(key)
	if err != nil {
		return err
	}
	err = os.Remove(dest)
	if errors.Is(err, os.ErrNotExist) {
		return nil
	}
	return err
}

func (l *LocalObjectStore) PresignPut(_ context.Context, _ string, _ time.Duration) (string, bool, error) {
	return "", false, nil
}

func (l *LocalObjectStore) PresignGet(_ context.Context, _ string, _ time.Duration) (string, bool, error) {
	return "", false, nil
}

// S3ObjectStore stores objects in any S3-compatible bucket (MinIO, AWS S3, R2, B2, etc.)
// and issues presigned URLs so encrypted payloads bypass the VPS when possible.
type S3ObjectStore struct {
	Client        *s3.Client
	PresignClient *s3.PresignClient
	Bucket        string
}

func NewS3ObjectStore(cfg blobConfig) (*S3ObjectStore, error) {
	if cfg.S3Bucket == "" {
		return nil, fmt.Errorf("S3_BUCKET is required for s3 backend")
	}
	region := cfg.S3Region
	if region == "" {
		region = "us-east-1"
	}
	staticCreds := credentials.NewStaticCredentialsProvider(cfg.S3AccessKey, cfg.S3SecretKey, "")
	awsCfg := aws.Config{
		Region:      region,
		Credentials: staticCreds,
	}

	client := s3.NewFromConfig(awsCfg, func(o *s3.Options) {
		if cfg.S3Endpoint != "" {
			o.BaseEndpoint = aws.String(cfg.S3Endpoint)
		}
		o.UsePathStyle = cfg.S3ForcePathStyle
	})

	presignBaseClient := client
	if cfg.S3PublicEndpoint != "" && cfg.S3PublicEndpoint != cfg.S3Endpoint {
		presignBaseClient = s3.NewFromConfig(awsCfg, func(o *s3.Options) {
			o.BaseEndpoint = aws.String(cfg.S3PublicEndpoint)
			o.UsePathStyle = cfg.S3ForcePathStyle
		})
	}
	presignClient := s3.NewPresignClient(presignBaseClient)

	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	if _, err := client.HeadBucket(ctx, &s3.HeadBucketInput{Bucket: aws.String(cfg.S3Bucket)}); err != nil {
		_, _ = client.CreateBucket(ctx, &s3.CreateBucketInput{Bucket: aws.String(cfg.S3Bucket)})
	}

	return &S3ObjectStore{
		Client:        client,
		PresignClient: presignClient,
		Bucket:        cfg.S3Bucket,
	}, nil
}

func (s *S3ObjectStore) BackendName() string { return "s3" }

func (s *S3ObjectStore) PutObject(ctx context.Context, key string, body io.Reader, size int64) error {
	clean, err := sanitizeObjectKey(key)
	if err != nil {
		return err
	}
	input := &s3.PutObjectInput{
		Bucket: aws.String(s.Bucket),
		Key:    aws.String(clean),
		Body:   body,
	}
	if size >= 0 {
		input.ContentLength = aws.Int64(size)
	}
	_, err = s.Client.PutObject(ctx, input)
	return err
}

func (s *S3ObjectStore) GetObject(ctx context.Context, key string) (io.ReadCloser, int64, error) {
	clean, err := sanitizeObjectKey(key)
	if err != nil {
		return nil, 0, err
	}
	resp, err := s.Client.GetObject(ctx, &s3.GetObjectInput{
		Bucket: aws.String(s.Bucket),
		Key:    aws.String(clean),
	})
	if err != nil {
		return nil, 0, err
	}
	var length int64
	if resp.ContentLength != nil {
		length = *resp.ContentLength
	}
	return resp.Body, length, nil
}

func (s *S3ObjectStore) HeadObject(ctx context.Context, key string) (bool, int64, error) {
	clean, err := sanitizeObjectKey(key)
	if err != nil {
		return false, 0, err
	}
	resp, err := s.Client.HeadObject(ctx, &s3.HeadObjectInput{
		Bucket: aws.String(s.Bucket),
		Key:    aws.String(clean),
	})
	if err != nil {
		var notFound *types.NotFound
		if errors.As(err, &notFound) || strings.Contains(err.Error(), "404") || strings.Contains(err.Error(), "NotFound") {
			return false, 0, nil
		}
		return false, 0, err
	}
	var length int64
	if resp.ContentLength != nil {
		length = *resp.ContentLength
	}
	return true, length, nil
}

func (s *S3ObjectStore) DeleteObject(ctx context.Context, key string) error {
	clean, err := sanitizeObjectKey(key)
	if err != nil {
		return err
	}
	_, err = s.Client.DeleteObject(ctx, &s3.DeleteObjectInput{
		Bucket: aws.String(s.Bucket),
		Key:    aws.String(clean),
	})
	return err
}

func (s *S3ObjectStore) PresignPut(ctx context.Context, key string, ttl time.Duration) (string, bool, error) {
	clean, err := sanitizeObjectKey(key)
	if err != nil {
		return "", true, err
	}
	req, err := s.PresignClient.PresignPutObject(ctx, &s3.PutObjectInput{
		Bucket: aws.String(s.Bucket),
		Key:    aws.String(clean),
	}, s3.WithPresignExpires(ttl))
	if err != nil {
		return "", true, err
	}
	return req.URL, true, nil
}

func (s *S3ObjectStore) PresignGet(ctx context.Context, key string, ttl time.Duration) (string, bool, error) {
	clean, err := sanitizeObjectKey(key)
	if err != nil {
		return "", true, err
	}
	req, err := s.PresignClient.PresignGetObject(ctx, &s3.GetObjectInput{
		Bucket: aws.String(s.Bucket),
		Key:    aws.String(clean),
	}, s3.WithPresignExpires(ttl))
	if err != nil {
		return "", true, err
	}
	return req.URL, true, nil
}

type CompletedMultipartPart struct {
	PartNumber int32  `json:"part_number"`
	ETag       string `json:"etag"`
}

type MultipartObjectStore interface {
	CreateMultipartUpload(ctx context.Context, key string) (string, error)
	PresignUploadPart(ctx context.Context, key, uploadID string, partNumber int32, ttl time.Duration) (string, error)
	CompleteMultipartUpload(ctx context.Context, key, uploadID string, parts []CompletedMultipartPart) error
	AbortMultipartUpload(ctx context.Context, key, uploadID string) error
	DeleteExpiredObjects(ctx context.Context, prefix string, cutoff time.Time) (int, error)
}

func (s *S3ObjectStore) CreateMultipartUpload(ctx context.Context, key string) (string, error) {
	clean, err := sanitizeObjectKey(key)
	if err != nil {
		return "", err
	}
	resp, err := s.Client.CreateMultipartUpload(ctx, &s3.CreateMultipartUploadInput{
		Bucket: aws.String(s.Bucket),
		Key:    aws.String(clean),
	})
	if err != nil {
		return "", err
	}
	if resp.UploadId == nil || *resp.UploadId == "" {
		return "", fmt.Errorf("s3 returned empty upload_id")
	}
	return *resp.UploadId, nil
}

func (s *S3ObjectStore) PresignUploadPart(ctx context.Context, key, uploadID string, partNumber int32, ttl time.Duration) (string, error) {
	clean, err := sanitizeObjectKey(key)
	if err != nil {
		return "", err
	}
	req, err := s.PresignClient.PresignUploadPart(ctx, &s3.UploadPartInput{
		Bucket:     aws.String(s.Bucket),
		Key:        aws.String(clean),
		UploadId:   aws.String(uploadID),
		PartNumber: aws.Int32(partNumber),
	}, s3.WithPresignExpires(ttl))
	if err != nil {
		return "", err
	}
	return req.URL, nil
}

func (s *S3ObjectStore) CompleteMultipartUpload(ctx context.Context, key, uploadID string, parts []CompletedMultipartPart) error {
	clean, err := sanitizeObjectKey(key)
	if err != nil {
		return err
	}
	completed := make([]types.CompletedPart, 0, len(parts))
	for _, p := range parts {
		completed = append(completed, types.CompletedPart{
			PartNumber: aws.Int32(p.PartNumber),
			ETag:       aws.String(p.ETag),
		})
	}
	_, err = s.Client.CompleteMultipartUpload(ctx, &s3.CompleteMultipartUploadInput{
		Bucket:   aws.String(s.Bucket),
		Key:      aws.String(clean),
		UploadId: aws.String(uploadID),
		MultipartUpload: &types.CompletedMultipartUpload{
			Parts: completed,
		},
	})
	return err
}

func (s *S3ObjectStore) AbortMultipartUpload(ctx context.Context, key, uploadID string) error {
	clean, err := sanitizeObjectKey(key)
	if err != nil {
		return err
	}
	_, err = s.Client.AbortMultipartUpload(ctx, &s3.AbortMultipartUploadInput{
		Bucket:   aws.String(s.Bucket),
		Key:      aws.String(clean),
		UploadId: aws.String(uploadID),
	})
	return err
}

func (s *S3ObjectStore) DeleteExpiredObjects(ctx context.Context, prefix string, cutoff time.Time) (int, error) {
	cleanPrefix, err := sanitizeObjectKey(prefix)
	if err != nil {
		return 0, err
	}
	if !strings.HasSuffix(cleanPrefix, "/") {
		cleanPrefix += "/"
	}
	deleted := 0
	paginator := s3.NewListObjectsV2Paginator(s.Client, &s3.ListObjectsV2Input{
		Bucket: aws.String(s.Bucket),
		Prefix: aws.String(cleanPrefix),
	})
	for paginator.HasMorePages() {
		page, err := paginator.NextPage(ctx)
		if err != nil {
			return deleted, err
		}
		for _, obj := range page.Contents {
			if obj.Key == nil || obj.LastModified == nil {
				continue
			}
			if obj.LastModified.Before(cutoff) {
				if delErr := s.DeleteObject(ctx, *obj.Key); delErr == nil {
					deleted++
				}
			}
		}
	}
	return deleted, nil
}
